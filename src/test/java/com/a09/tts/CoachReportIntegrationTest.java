package com.a09.tts;

import com.a09.tts.coach.CoachReportJobs;
import com.a09.tts.coach.CoachReviewGenerator;
import com.a09.tts.coach.CoachSessions;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.annotation.EnableTransactionManagement;

import javax.sql.DataSource;
import java.net.InetSocketAddress;
import java.util.Map;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="COACH_LIVE_REPORT_DB",matches="jdbc:mysql://127[.]0[.]0[.]1:3309/tts_coach_verify_[a-f0-9]+[?].*")
class CoachReportIntegrationTest {
    @Configuration
    @EnableTransactionManagement
    @Import({CoachSessions.class,CoachReportJobs.class})
    static class Database {
        @Bean DataSource dataSource() {
            return new DriverManagerDataSource(System.getenv("COACH_LIVE_REPORT_DB"),System.getenv("VERIFY_USER"),System.getenv("VERIFY_PASSWORD"));
        }
        @Bean JdbcTemplate db(DataSource source) { return new JdbcTemplate(source); }
        @Bean DataSourceTransactionManager transactionManager(DataSource source) { return new DataSourceTransactionManager(source); }
    }
    @Test void validateRecoveryRetryReferencesAndRealChineseReport() throws Exception {
        try(var context=new AnnotationConfigApplicationContext(Database.class)) {
            var db=context.getBean(JdbcTemplate.class);
            Flyway.configure().dataSource(context.getBean(DataSource.class)).load().migrate();
            db.update("INSERT INTO user(username,password,permission) VALUES('coach_report_student','fixture',0)");
            int owner=db.queryForObject("SELECT user_id FROM user WHERE username='coach_report_student'",Integer.class);
            var sessions=context.getBean(CoachSessions.class);
            var jobs=context.getBean(CoachReportJobs.class);
            String sid=(String)sessions.create(owner,"travel").get("sessionId");
            String original="Yesterday I go to the station and buyed a ticket.";
            String client=UUID.randomUUID().toString();
            var first=sessions.begin(sid,owner,client,original,false);
            // An expired generation is recovered even when a different Java worker takes over.
            db.update("UPDATE coach_session SET lease_until=NOW(6)-INTERVAL 1 SECOND WHERE id=?",sid);
            sessions.detail(sid,owner);
            var retry=sessions.begin(sid,owner,client,original,true);
            assertFalse(sessions.settle(first,"stale answer",true));
            assertTrue(sessions.settle(retry,"Where did you go next?",true));
            assertEquals(2,db.queryForObject("SELECT count(*) FROM coach_message",Integer.class));
            sessions.finish(sid,owner);
            String event=db.queryForObject("SELECT event_id FROM coach_outbox",String.class);
            assertEquals("INVALID",jobs.claim(UUID.randomUUID().toString(),sid).status());
            var delivery=jobs.nextDelivery();
            assertNull(jobs.nextDelivery());
            jobs.defer(delivery);
            db.update("UPDATE coach_outbox SET next_retry_at=NOW(6)");
            var next=jobs.nextDelivery();
            jobs.confirm(delivery);
            assertEquals("PUBLISHING",db.queryForObject("SELECT status FROM coach_outbox",String.class));
            jobs.confirm(next);
            var lost=jobs.claim(event,sid);
            assertEquals("PROCESSING",jobs.claim(event,sid).status());
            db.update("UPDATE coach_report SET lease_until=NOW(6)-INTERVAL 1 SECOND");
            jobs.recoverExpired();
            assertFalse(jobs.renew(sid,lost.id()));
            var current=jobs.claim(event,sid);
            var mapper=new ObjectMapper();
            String quotedId=db.queryForObject("SELECT id FROM coach_message WHERE role='USER'",String.class);
            assertFalse(jobs.matches(UUID.randomUUID().toString(),quotedId,original));
            // Deliberately faulty external response. The persisted report must stay empty.
            var fake=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
            byte[] invalid=mapper.writeValueAsBytes(Map.of("scenarioCompletion","完成","summary","练习","strengths",java.util.List.of(),
                    "nextGoals",java.util.List.of("练习过去时"),"corrections",java.util.List.of(Map.of("messageId",quotedId,
                    "original","invented quote","revised","revision","explanation","说明","type","语法"))));
            fake.createContext("/internal/reports", exchange->{
                exchange.getResponseHeaders().add("Content-Type","application/json");
                exchange.sendResponseHeaders(200,invalid.length);
                try(var out=exchange.getResponseBody()){out.write(invalid);}
            });
            fake.start();
            try {
                var faulty=new CoachReviewGenerator(jobs,mapper,"http://127.0.0.1:"+fake.getAddress().getPort(),"test");
                assertThrows(IllegalArgumentException.class,()->faulty.generate(sid,current.id()));
            } finally {fake.stop(0);}
            assertFalse(jobs.failed(sid,current.id(),0));
            assertFalse(jobs.failed(sid,jobs.claim(event,sid).id(),0));
            assertTrue(jobs.failed(sid,jobs.claim(event,sid).id(),0));
            assertEquals("FAILED",sessions.report(sid,owner).get("status"));
            sessions.retryReport(sid,owner);
            var real=jobs.claim(event,sid);
            var generator=new CoachReviewGenerator(jobs,mapper,System.getenv("COACH_AGENT_URL"),System.getenv("COACH_SERVICE_TOKEN"));
            generator.generate(sid,real.id());
            var report=sessions.report(sid,owner);
            assertEquals("COMPLETED",report.get("status"));
            var content=mapper.readTree((String)report.get("reportJson"));
            assertTrue(content.get("summary").asText().codePoints().anyMatch(c->Character.UnicodeScript.of(c)==Character.UnicodeScript.HAN));
            var corrections=content.get("corrections");
            assertFalse(corrections.isEmpty());
            for(var c:corrections) {
                assertEquals(quotedId,c.get("messageId").asText());
                assertEquals(original,c.get("original").asText());
            }
            assertEquals("COMPLETED",jobs.claim(event,sid).status());
            assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM coach_report",Integer.class));
            System.out.println("Real Chinese report corrections validated: "+corrections.size());
        }
    }
}
