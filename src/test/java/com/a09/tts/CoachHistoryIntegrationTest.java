package com.a09.tts;

import com.a09.tts.coach.CoachSessions;
import com.a09.tts.coach.CoachToolController;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="COACH_LIVE_REPORT_DB",matches="jdbc:mysql://127[.]0[.]0[.]1:3309/tts_coach_verify_[a-f0-9]+[?].*")
class CoachHistoryIntegrationTest {
    @Test void olderEvidenceIsScopedAndOnlyCompletedPairsEnterContext() {
        try(var ctx=new AnnotationConfigApplicationContext(CoachReportIntegrationTest.Database.class)) {
            var db=ctx.getBean(JdbcTemplate.class);
            Flyway.configure().dataSource(ctx.getBean(javax.sql.DataSource.class)).load().migrate();
            db.update("INSERT INTO user(username,password,permission) VALUES('history_owner','fixture',0),('history_other','fixture',0)");
            int owner=db.queryForObject("SELECT user_id FROM user WHERE username='history_owner'",Integer.class);
            int other=db.queryForObject("SELECT user_id FROM user WHERE username='history_other'",Integer.class);
            var sessions=ctx.getBean(CoachSessions.class);
            String sid=(String)sessions.create(owner,"travel").get("sessionId");
            String foreign=(String)sessions.create(other,"travel").get("sessionId");
            var otherTurn=sessions.begin(foreign,other,UUID.randomUUID().toString(),"private other sentence",false);
            for(int i=1;i<=9;i++) {
                var t=sessions.begin(sid,owner,UUID.randomUUID().toString(),"student "+i,false);
                sessions.settle(t,"reply "+i,i!=8);
            }
            var curr=sessions.begin(sid,owner,UUID.randomUUID().toString(),"my first sentence",false);
            var history=sessions.history(curr);
            assertEquals(12,history.size());
            assertTrue(history.stream().noneMatch(m->"student 1".equals(m.get("content")) || "student 8".equals(m.get("content"))));
            assertEquals("student 1",sessions.search(sid,curr.attempt(),"turn:1",1).get(0).get("content"));
            assertTrue(sessions.search(sid,curr.attempt(),"turn:8",1).isEmpty());
            assertThrows(SecurityException.class,()->sessions.search(foreign,curr.attempt(),"",1));
            assertThrows(SecurityException.class,()->sessions.search(sid,otherTurn.attempt(),"",1));
            var tool=new CoachToolController(sessions,"service-fixture");
            assertThrows(SecurityException.class,()->tool.search("Bearer unrelated",curr.attempt(),
                    new CoachToolController.Search(UUID.fromString(sid),"turn:1",1)));
            sessions.settle(curr,"completed",true);
            assertThrows(SecurityException.class,()->sessions.search(sid,curr.attempt(),"turn:1",1));
        }
    }
}
