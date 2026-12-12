package com.a09.tts.coach;

import com.a09.tts.api.ConflictException;
import com.a09.tts.api.ResourceNotFoundException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class CoachSessions {
    private static final Map<String,String> SCENES = Map.of(
            "travel","旅游咨询","shopping","购物","greeting","日常问候","english_intro","英语自我介绍");
    private static final String SESSION = """
            SELECT id AS sessionId, scenario_code AS scenarioCode, scenario_name AS scenarioName,
                   status,current_turn AS currentTurn,started_at AS startedAt,finished_at AS finishedAt,
                   (active_attempt IS NOT NULL) AS generating
            FROM coach_session WHERE user_id=?
            """;
    private static final String MESSAGES = """
            SELECT id AS messageId,client_message_id AS clientMessageId,turn_no AS turnNo,role,content,status
            FROM coach_message WHERE session_id=? AND user_id=? ORDER BY turn_no,role DESC
            """;
    private final JdbcTemplate db;
    public CoachSessions(JdbcTemplate db) { this.db = db; }

    public record Turn(String session, int owner, String clientId, int number, String attempt,
                       String scenario, String content, String status, String answer, boolean acquired) {}

    @Transactional
    public Map<String,Object> create(int owner, String scenario) {
        if (scenario == null || !SCENES.containsKey(scenario)) throw new IllegalArgumentException("无效练习场景");
        String id = UUID.randomUUID().toString();
        db.update("INSERT INTO coach_session(id,user_id,scenario_code,scenario_name,status) VALUES(?,?,?,?,'ACTIVE')",
                id,owner,scenario,SCENES.get(scenario));
        return db.queryForMap(SESSION+" AND id=?",owner,id);
    }

    public List<Map<String,Object>> list(int owner) {
        return db.queryForList(SESSION+" ORDER BY started_at DESC,id DESC",owner);
    }

    // All writers lock the same parent row before allocating, completing or recovering a generation.
    private Map<String,Object> lock(String id,int owner) {
        var rows = db.queryForList("""
                SELECT current_turn,scenario_code,status,active_attempt,
                       (lease_until<=CURRENT_TIMESTAMP(6)) AS expired
                FROM coach_session WHERE id=? AND user_id=? FOR UPDATE
                """,id,owner);
        if (rows.isEmpty()) throw new ResourceNotFoundException("练习不存在");
        var row=rows.get(0);
        if (row.get("active_attempt")!=null && ((Number)row.get("expired")).intValue()==1) {
            db.update("UPDATE coach_message SET status='FAILED' WHERE session_id=? AND turn_no=? AND role='ASSISTANT' AND status='GENERATING'",id,row.get("current_turn"));
            db.update("UPDATE coach_session SET active_attempt=NULL,lease_until=NULL WHERE id=?",id);
            row.put("active_attempt",null);
        }
        return row;
    }

    @Transactional
    public Map<String,Object> detail(String id,int owner) {
        lock(id,owner);
        var session=db.queryForMap(SESSION+" AND id=?",owner,id);
        session.put("messages",db.queryForList(MESSAGES,id,owner));
        session.put("reportStatus",report(id,owner).get("status"));
        return session;
    }

    @Transactional
    public Turn begin(String id,int owner,String clientId,String content,boolean retry) {
        if (content==null || content.isBlank() || content.length()>2000) throw new IllegalArgumentException("请输入 1 至 2000 字符");
        var session=lock(id,owner);
        int number=((Number)session.get("current_turn")).intValue();
        String scenario=(String)session.get("scenario_code");
        var old=db.queryForList("""
                SELECT u.turn_no,u.content,a.status,a.content AS answer FROM coach_message u JOIN coach_message a
                  ON a.session_id=u.session_id AND a.turn_no=u.turn_no AND a.role='ASSISTANT'
                WHERE u.session_id=? AND u.client_message_id=? AND u.role='USER'
                """,id,clientId);
        if (!old.isEmpty()) {
            var row=old.get(0);
            int previous=((Number)row.get("turn_no")).intValue();
            if (!content.equals(row.get("content"))) throw conflict("同一消息编号对应不同文本");
            String status=(String)row.get("status");
            if (!retry || !"FAILED".equals(status))
                return new Turn(id,owner,clientId,previous,null,scenario,content,status,(String)row.get("answer"),false);
            if (previous!=number) throw conflict("只能重试最近一轮");
        }
        if (!"ACTIVE".equals(session.get("status")) || session.get("active_attempt")!=null) throw conflict("练习已结束或已有回复正在生成");
        String attempt=UUID.randomUUID().toString();
        if (old.isEmpty()) {
            number++;
            db.update("""
                    INSERT INTO coach_message(id,session_id,user_id,client_message_id,turn_no,role,content,status)
                    VALUES(UUID(),?,?,?,?,'USER',?,'COMPLETED'),(UUID(),?,?,?,?,'ASSISTANT','','GENERATING')
                    """,id,owner,clientId,number,content,id,owner,clientId,number);
        } else {
            db.update("UPDATE coach_message SET status='GENERATING' WHERE session_id=? AND turn_no=? AND role='ASSISTANT'",id,number);
        }
        db.update("UPDATE coach_session SET current_turn=?,active_attempt=?,lease_until=DATE_ADD(NOW(6),INTERVAL 100 SECOND) WHERE id=?",number,attempt,id);
        return new Turn(id,owner,clientId,number,attempt,scenario,content,"GENERATING","",true);
    }

    public List<Map<String,Object>> history(Turn t) {
        var pairs=db.queryForList("""
                SELECT u.content AS student,a.content AS assistant FROM coach_message u JOIN coach_message a
                 ON a.session_id=u.session_id AND a.turn_no=u.turn_no AND a.role='ASSISTANT' AND a.status='COMPLETED'
                WHERE u.session_id=? AND u.user_id=? AND u.role='USER' AND u.turn_no<?
                ORDER BY u.turn_no DESC LIMIT 6
                """,t.session(),t.owner(),t.number());
        Collections.reverse(pairs);
        List<Map<String,Object>> messages=new ArrayList<>();
        for(var pair:pairs) {
            messages.add(Map.of("role","user","content",pair.get("student")));
            messages.add(Map.of("role","assistant","content",pair.get("assistant")));
        }
        return messages;
    }

    @Transactional
    public boolean settle(Turn t,String text,boolean success) {
        var session=lock(t.session(),t.owner());
        if (!t.attempt().equals(session.get("active_attempt"))) return false;
        db.update("UPDATE coach_message SET content=?,status=? WHERE session_id=? AND turn_no=? AND role='ASSISTANT'",
                success?text:"",success?"COMPLETED":"FAILED",t.session(),t.number());
        db.update("UPDATE coach_session SET active_attempt=NULL,lease_until=NULL WHERE id=?",t.session());
        return true;
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> search(String session,String scope,String keyword,int limit) {
        if(keyword==null || keyword.length()>80 || limit<1 || limit>5) throw new IllegalArgumentException("无效查询");
        var owners=db.queryForList("SELECT user_id FROM coach_session WHERE id=? AND active_attempt=? AND lease_until>NOW(6)",Integer.class,session,scope);
        if(owners.isEmpty()) throw new SecurityException("无效轮次授权");
        String sql="""
                SELECT m.id AS messageId,m.turn_no AS turnNo,m.content FROM coach_message m JOIN coach_session s
                  ON m.session_id=s.id AND m.user_id=s.user_id
                JOIN coach_message a ON a.session_id=m.session_id AND a.turn_no=m.turn_no AND a.role='ASSISTANT' AND a.status='COMPLETED'
                WHERE s.id=? AND s.user_id=? AND s.active_attempt=? AND s.lease_until>NOW(6)
                  AND m.role='USER' AND m.status='COMPLETED' AND m.turn_no<s.current_turn
                """;
        if(keyword.matches("turn:[0-9]{1,8}"))
            return db.queryForList(sql+" AND m.turn_no=? LIMIT ?",session,owners.get(0),scope,Integer.parseInt(keyword.substring(5)),limit);
        return db.queryForList(sql+" AND LOCATE(?,m.content)>0 ORDER BY m.turn_no DESC LIMIT ?",session,owners.get(0),scope,keyword,limit);
    }

    @Transactional
    public Map<String,Object> finish(String id,int owner) {
        var s=lock(id,owner);
        if ("ACTIVE".equals(s.get("status"))) {
            if(s.get("active_attempt")!=null) throw conflict("请等待本轮生成结束");
            if(((Number)s.get("current_turn")).intValue()==0) throw conflict("请先完成一轮练习");
            db.update("UPDATE coach_session SET status='FINISHED',finished_at=NOW(6) WHERE id=?",id);
            db.update("INSERT INTO coach_report(id,session_id,user_id,status) VALUES(UUID(),?,?,'PENDING')",id,owner);
            db.update("""
                    INSERT INTO coach_outbox(event_id,aggregate_id,event_type,payload,status)
                    SELECT eid,?,'REPORT_REQUESTED',JSON_OBJECT('eventId',eid,'sessionId',?),'PENDING' FROM (SELECT UUID() AS eid LIMIT 1) e
                    """,id,id);
        }
        return report(id,owner);
    }

    @Transactional
    public Map<String,Object> retryReport(String id,int owner) {
        lock(id,owner);
        int changed=db.update("""
                UPDATE coach_report SET status='PENDING',retry_count=0,error_message=NULL
                WHERE session_id=? AND user_id=? AND status='FAILED'
                """,id,owner);
        if(changed==1) db.update("""
                UPDATE coach_outbox SET status='PENDING',claim_id=NULL,next_retry_at=NOW(6)
                WHERE aggregate_id=? AND event_type='REPORT_REQUESTED'
                """,id);
        return report(id,owner);
    }

    public Map<String,Object> report(String id,int owner) {
        var rows=db.queryForList("""
                SELECT COALESCE(r.status,'NOT_REQUESTED') AS status,r.report_json AS reportJson,r.error_message AS errorMessage
                FROM coach_session s LEFT JOIN coach_report r ON r.session_id=s.id WHERE s.id=? AND s.user_id=?
                """,id,owner);
        if(rows.isEmpty()) throw new ResourceNotFoundException("练习不存在");
        return rows.get(0);
    }
    private static ConflictException conflict(String message) { return new ConflictException("COACH_CONFLICT",message); }
}
