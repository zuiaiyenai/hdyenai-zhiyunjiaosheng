package com.a09.tts.coach;

import com.a09.tts.auth.CurrentUser;
import com.a09.tts.api.ServiceUnavailableException;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.annotation.PreDestroy;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.*;

@RestController
@RequestMapping({"/coach/sessions","/api/coach/sessions"})
public class CoachController {
    private final CoachSessions sessions;
    private final WebClient agent;
    private final String token;
    private final ThreadPoolExecutor workers=new ThreadPoolExecutor(0,8,30,TimeUnit.SECONDS,new SynchronousQueue<>());

    public CoachController(CoachSessions sessions,@Value("${coach.agent.url:http://127.0.0.1:8094}") String url,
                           @Value("${COACH_SERVICE_TOKEN:}") String token) {
        this.sessions=sessions;
        this.agent=WebClient.builder().baseUrl(url).build();
        this.token=token;
    }

    public record Create(@NotBlank String scenarioCode) {}
    public record Send(@NotNull UUID clientMessageId,@NotBlank @Size(max=2000) String content,boolean retry) {}
    private static int owner(HttpServletRequest request) { return CurrentUser.require(request).userId(); }

    @PostMapping public Object create(@Valid @RequestBody Create body,HttpServletRequest request) {
        return sessions.create(owner(request),body.scenarioCode());
    }
    @GetMapping public Object list(HttpServletRequest request) { return sessions.list(owner(request)); }
    @GetMapping("/{id}") public Object detail(@PathVariable UUID id,HttpServletRequest request) {
        return sessions.detail(id.toString(),owner(request));
    }
    @PostMapping("/{id}/finish") public Object finish(@PathVariable UUID id,HttpServletRequest request) {
        return sessions.finish(id.toString(),owner(request));
    }
    @PostMapping("/{id}/report/retry") public Object retryReport(@PathVariable UUID id,HttpServletRequest request) {
        return sessions.retryReport(id.toString(),owner(request));
    }
    @GetMapping("/{id}/report") public Object report(@PathVariable UUID id,HttpServletRequest request) {
        return sessions.report(id.toString(),owner(request));
    }

    @PostMapping(value="/{id}/turns",produces=MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter send(@PathVariable UUID id,@Valid @RequestBody Send body,HttpServletRequest request) {
        if(token.isBlank()) throw new ServiceUnavailableException("陪练服务尚未配置");
        var turn=sessions.begin(id.toString(),owner(request),body.clientMessageId().toString(),body.content(),body.retry());
        SseEmitter stream=new SseEmitter(90000L);
        if(!turn.acquired()) {
            emit(stream,"message_started",metadata(turn));
            if("COMPLETED".equals(turn.status())) emit(stream,"message_completed",Map.of("content",turn.answer()));
            if("FAILED".equals(turn.status())) emit(stream,"error",Map.of("code","generation_failed"));
            stream.complete();
            return stream;
        }
        try {
            workers.execute(()->generate(turn,stream));
        } catch(RejectedExecutionException busy) {
            sessions.settle(turn,"",false);
            throw new ServiceUnavailableException("陪练服务繁忙，请重试");
        }
        return stream;
    }

    private static Map<String,Object> metadata(CoachSessions.Turn t) {
        return Map.of("clientMessageId",t.clientId(),"turnNo",t.number(),"status",t.status());
    }

    private void generate(CoachSessions.Turn t,SseEmitter stream) {
        boolean connected=emit(stream,"message_started",metadata(t));
        StringBuilder answer=new StringBuilder();
        String error="agent_unavailable";
        try {
            var payload=Map.of("session_id",t.session(),"scenario_code",t.scenario(),"recent_messages",sessions.history(t),
                    "current_user_message",t.content(),"scope_token",t.attempt());
            var events=agent.post().uri("/internal/turns").headers(h->h.setBearerAuth(token)).bodyValue(payload)
                    .retrieve().bodyToFlux(JsonNode.class).timeout(Duration.ofSeconds(65)).take(Duration.ofSeconds(75));
            for(var event:events.toIterable(1)) {
                String type=event.path("event").asText();
                if("token".equals(type)) {
                    String text=event.path("text").asText();
                    answer.append(text);
                    if(answer.length()>12000) break;
                    if(connected) connected=emit(stream,"token",Map.of("text",text));
                } else if("message_completed".equals(type) && !answer.isEmpty()) {
                    if(sessions.settle(t,answer.toString(),true)) {
                        if(connected) emit(stream,"message_completed",Map.of("content",answer.toString()));
                        return;
                    }
                    break;
                } else if("error".equals(type)) {
                    String code=event.path("code").asText();
                    if(code.matches("[a-z_]{1,50}")) error=code;
                    break;
                } else break;
            }
        } catch(RuntimeException ignored) {
            // The client receives a stable error; no learner text or service credentials are logged.
        } finally {
            // A completed attempt has already released its lease; this update cannot change it.
            try {
                if(sessions.settle(t,"",false) && connected) emit(stream,"error",Map.of("code",error));
            } finally { stream.complete(); }
        }
    }

    private static boolean emit(SseEmitter stream,String name,Object data) {
        try { stream.send(SseEmitter.event().name(name).data(data,MediaType.APPLICATION_JSON)); return true; }
        catch(IOException | IllegalStateException disconnected) { return false; }
    }
    @PreDestroy public void shutdown() { workers.shutdownNow(); }
}
