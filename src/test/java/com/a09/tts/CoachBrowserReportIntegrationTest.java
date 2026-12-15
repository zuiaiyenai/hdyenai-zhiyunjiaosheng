package com.a09.tts;

import com.a09.tts.coach.CoachReportJobs;
import com.a09.tts.coach.CoachReviewGenerator;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** Opt-in direct generation for browser rendering when no broker is available. */
@EnabledIfEnvironmentVariable(named="COACH_LIVE_REPORT_DB",matches="jdbc:mysql://127[.]0[.]0[.]1:3309/tts_coach_verify_[a-f0-9]+[?].*")
class CoachBrowserReportIntegrationTest {
    @Test void generatePendingBrowserReportDirectly() {
        try(var ctx=new AnnotationConfigApplicationContext(CoachReportIntegrationTest.Database.class)) {
            var jobs=ctx.getBean(CoachReportJobs.class);
            var jdbc=ctx.getBean(JdbcTemplate.class);
            var event=jdbc.queryForMap("SELECT event_id,aggregate_id FROM coach_outbox WHERE status='PENDING'");
            String sid=(String)event.get("aggregate_id");
            var claim=jobs.claim((String)event.get("event_id"),sid);
            assertEquals("ACQUIRED",claim.status());
            new CoachReviewGenerator(jobs,new ObjectMapper(),System.getenv("COACH_AGENT_URL"),System.getenv("COACH_SERVICE_TOKEN"))
                    .generate(sid,claim.id());
            assertEquals("COMPLETED",jdbc.queryForObject("SELECT status FROM coach_report WHERE session_id=?",String.class,sid));
        }
    }
}
