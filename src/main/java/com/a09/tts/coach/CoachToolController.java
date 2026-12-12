package com.a09.tts.coach;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.UUID;

@RestController
public class CoachToolController {
    private final String serviceToken;
    private final CoachSessions sessions;
    public CoachToolController(CoachSessions sessions,@Value("${COACH_SERVICE_TOKEN:}") String serviceToken) {
        this.sessions=sessions;
        this.serviceToken=serviceToken;
    }
    public record Search(@NotNull UUID session_id,@NotNull @Size(max=80) String keyword,@Min(1) @Max(5) int limit) {}

    @PostMapping("/internal/coach/search")
    public Object search(@RequestHeader(value="Authorization",defaultValue="") String auth,
                         @RequestHeader(value="X-Coach-Scope",defaultValue="") String scope,@Valid @RequestBody Search query) {
        if(serviceToken.isBlank() || !MessageDigest.isEqual(("Bearer "+serviceToken).getBytes(StandardCharsets.UTF_8),
                auth.getBytes(StandardCharsets.UTF_8)) || scope.isBlank()) throw new SecurityException("内部服务认证失败");
        return sessions.search(query.session_id().toString(),scope,query.keyword(),query.limit());
    }
}
