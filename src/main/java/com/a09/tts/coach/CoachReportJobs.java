package com.a09.tts.coach;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class CoachReportJobs {
    private final JdbcTemplate db;
    public CoachReportJobs(JdbcTemplate db) { this.db=db; }

    public record Delivery(String eventId, String claim, String payload) {}
    public record Claim(String status, String id) {}

    @Transactional
    public Delivery nextDelivery() {
        var rows=db.queryForList("""
                SELECT event_id,payload FROM coach_outbox WHERE status IN ('PENDING','PUBLISHING')
                  AND next_retry_at<=NOW(6) ORDER BY next_retry_at,id LIMIT 1 FOR UPDATE SKIP LOCKED
                """);
        if (rows.isEmpty()) return null;
        var row=rows.get(0);
        String event=(String)row.get("event_id"), claim=UUID.randomUUID().toString();
        db.update("UPDATE coach_outbox SET status='PUBLISHING',claim_id=?,next_retry_at=DATE_ADD(NOW(6),INTERVAL 30 SECOND) WHERE event_id=?",claim,event);
        return new Delivery(event,claim,(String)row.get("payload"));
    }

    public void confirm(Delivery d) {
        db.update("UPDATE coach_outbox SET status='SENT',published_at=NOW(6),claim_id=NULL WHERE event_id=? AND claim_id=?",d.eventId(),d.claim());
    }
    public void defer(Delivery d) {
        db.update("""
                UPDATE coach_outbox SET status='PENDING',claim_id=NULL,
                  next_retry_at=TIMESTAMPADD(SECOND,LEAST(60,2+retry_count*3),NOW(6)),retry_count=retry_count+1
                WHERE event_id=? AND claim_id=?
                """,d.eventId(),d.claim());
    }

    @Transactional
    public Claim claim(String event,String session) {
        var reports=db.queryForList("""
                SELECT r.status FROM coach_report r JOIN coach_outbox o ON o.aggregate_id=r.session_id
                JOIN coach_session s ON s.id=r.session_id AND s.user_id=r.user_id AND s.status='FINISHED'
                WHERE o.event_id=? AND o.event_type='REPORT_REQUESTED' AND r.session_id=? FOR UPDATE
                """,event,session);
        if(reports.isEmpty()) return new Claim("INVALID",null);
        String status=(String)reports.get(0).get("status");
        if(!"PENDING".equals(status)) return new Claim(status,null);
        String id=UUID.randomUUID().toString();
        db.update("UPDATE coach_report SET status='PROCESSING',claim_id=?,lease_until=TIMESTAMPADD(SECOND,100,NOW(6)) WHERE session_id=?",id,session);
        return new Claim("ACQUIRED",id);
    }

    public List<Map<String,Object>> section(String session,int offset) {
        return db.queryForList("""
                SELECT u.id AS messageId,u.content AS original,
                  IF(a.status='COMPLETED',a.content,'') AS reply
                FROM coach_message u JOIN coach_message a ON a.session_id=u.session_id AND a.turn_no=u.turn_no AND a.role='ASSISTANT'
                WHERE u.session_id=? AND u.role='USER' AND u.status='COMPLETED' ORDER BY u.turn_no LIMIT 6 OFFSET ?
                """,session,offset);
    }
    public String scenario(String session) {
        return db.queryForObject("SELECT scenario_name FROM coach_session WHERE id=?",String.class,session);
    }
    public boolean renew(String session,String claim) {
        return db.update("UPDATE coach_report SET lease_until=TIMESTAMPADD(SECOND,100,NOW(6)) WHERE session_id=? AND claim_id=?",session,claim)==1;
    }

    // Compare the full student sentence with exact case, punctuation and whitespace at save time.
    public boolean matches(String session,String message,String text) {
        var rows=db.queryForList("SELECT content FROM coach_message WHERE id=? AND session_id=? AND role='USER' AND status='COMPLETED'",String.class,message,session);
        return rows.size()==1 && text.equals(rows.get(0));
    }
    public void complete(String session,String claim,String json) {
        db.update("UPDATE coach_report SET status='COMPLETED',report_json=?,error_message=NULL,claim_id=NULL,lease_until=NULL WHERE session_id=? AND claim_id=?",json,session,claim);
    }

    @Transactional
    public boolean failed(String session,String claim,int delay) {
        var counts=db.queryForList("SELECT retry_count FROM coach_report WHERE session_id=? AND claim_id=? FOR UPDATE",Integer.class,session,claim);
        if(counts.isEmpty()) return false;
        boolean finalFailure=counts.get(0)>=2;
        db.update("""
                UPDATE coach_report SET status=?,error_message=?,retry_count=retry_count+1,claim_id=NULL,lease_until=NULL
                WHERE session_id=? AND claim_id=?
                """,finalFailure?"FAILED":"PENDING","复盘生成或原句校验失败",session,claim);
        if (!finalFailure) requeue(session,delay*(counts.get(0)+1));
        return finalFailure;
    }

    @Transactional
    public void recoverExpired() {
        var ids=db.queryForList("SELECT session_id FROM coach_report WHERE status='PROCESSING' AND lease_until<=NOW(6) LIMIT 16 FOR UPDATE SKIP LOCKED",String.class);
        for(String session:ids) {
            db.update("UPDATE coach_report SET status='PENDING',claim_id=NULL,lease_until=NULL WHERE session_id=?",session);
            requeue(session,0);
        }
    }
    private void requeue(String session,int delay) {
        db.update("UPDATE coach_outbox SET status='PENDING',claim_id=NULL,next_retry_at=TIMESTAMPADD(SECOND,?,NOW(6)) WHERE aggregate_id=? AND event_type='REPORT_REQUESTED'",delay,session);
    }
}
