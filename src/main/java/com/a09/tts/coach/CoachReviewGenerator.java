package com.a09.tts.coach;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;
import java.time.Duration;
import java.util.List;
import java.util.Map;

@Service
public class CoachReviewGenerator {
    private final CoachReportJobs jobs;
    private final WebClient agent;
    private final ObjectMapper json;
    public CoachReviewGenerator(CoachReportJobs jobs,ObjectMapper json,@Value("${coach.agent.url:http://127.0.0.1:8094}") String url,
            @Value("${COACH_SERVICE_TOKEN:}") String token) {
        this.jobs=jobs;
        this.json=json;
        this.agent=WebClient.builder().baseUrl(url).defaultHeaders(h->h.setBearerAuth(token)).build();
    }
    public void generate(String session,String claim) {
        ObjectNode report=json.createObjectNode();
        for (String key: List.of("strengths","corrections","nextGoals")) report.putArray(key);
        String scenario=jobs.scenario(session);
        for(int offset=0;;offset+=6) {
            var turns=jobs.section(session,offset);
            if(turns.isEmpty()) break;
            if(!jobs.renew(session,claim)) return;
            JsonNode part=agent.post().uri("/internal/reports").bodyValue(Map.of("scenario",scenario,"turns",turns))
                    .retrieve().bodyToMono(JsonNode.class).block(Duration.ofSeconds(65));
            if(part==null || !part.isObject()) throw new IllegalArgumentException("Missing report");
            for(String key:List.of("scenarioCompletion","summary")) {
                var value=requiredText(part,key);
                report.put(key,report.has(key)?report.get(key).asText()+"\n"+value:value);
            }
            for(String key:List.of("strengths","corrections","nextGoals")) {
                if(!part.path(key).isArray() || ("nextGoals".equals(key) && part.path(key).isEmpty())) throw new IllegalArgumentException(key);
                for(var item:part.get(key)) {
                    if("corrections".equals(key)) {
                        for(String field:List.of("messageId","original","revised","explanation","type")) requiredText(item,field);
                        if(!jobs.matches(session,item.get("messageId").asText(),item.get("original").asText()))
                            throw new IllegalArgumentException("Unknown learner quotation");
                    } else if(!item.isTextual() || item.asText().isBlank()) throw new IllegalArgumentException(key);
                    report.withArray(key).add(item);
                }
            }
        }
        if(!report.has("summary")) throw new IllegalArgumentException("Empty transcript");
        jobs.complete(session,claim,report.toString());
    }
    private static String requiredText(JsonNode node,String key) {
        var value=node.path(key);
        if(!value.isTextual() || value.asText().isBlank()) throw new IllegalArgumentException(key);
        return value.asText();
    }
}
