package kr.doggabi.server.ai;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import static kr.doggabi.server.ai.AiTypes.*;

@Repository
class AiRepository {
    final JdbcTemplate jdbc;
    AiRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    JdbcTemplate jdbc() { return jdbc; }
    private Row row(ResultSet r, int ignored) throws SQLException {
        String status = r.getString("result_status");
        return new Row(r.getString("request_id"), r.getString("uid"), r.getString("client_request_id"),
                r.getString("fingerprint"), r.getString("context_id"), r.getString("chat_session_id"),
                r.getString("site_id"), r.getString("story_id"), State.valueOf(r.getString("state")),
                status == null ? null : Status.valueOf(status), Charge.valueOf(r.getString("charge_state")),
                r.getString("delivery_id"), r.getString("quota_day"), r.getString("created_at"),
                r.getString("deadline_at"), r.getString("expires_at"), r.getString("retry_of_request_id"),
                r.getString("error_code"));
    }
    Row find(String uid, String id) {
        List<Row> found = jdbc.query("SELECT * FROM ai_question_requests WHERE uid=? AND request_id=?", this::row, uid, id);
        return found.isEmpty() ? null : found.get(0);
    }
    Row byClient(String uid, String clientId) {
        List<Row> found = jdbc.query("SELECT * FROM ai_question_requests WHERE uid=? AND client_request_id=?", this::row, uid, clientId);
        return found.isEmpty() ? null : found.get(0);
    }
    List<Row> unfinished() {
        return jdbc.query("SELECT * FROM ai_question_requests WHERE state IN ('PROCESSING','DELIVERY_PENDING')", this::row);
    }
    List<Row> expired(String now) {
        return jdbc.query("SELECT * FROM ai_question_requests WHERE expires_at<=?", this::row, now);
    }
    /** Only invoked after Firebase ID-token verification. Anonymous users are not fake members. */
    void member(String uid) {
        var found = jdbc.queryForList("SELECT status FROM users WHERE uid=?", uid);
        if (!found.isEmpty() && !"active".equals(found.get(0).get("status")))
            throw new AiException(403, "AUTH_ACCOUNT_DELETING");
        jdbc.update("INSERT INTO ai_principals(uid,member_uid) VALUES(?,?) ON CONFLICT(uid) DO UPDATE SET member_uid=excluded.member_uid",
                uid, found.isEmpty() ? null : uid);
    }
    boolean active(String uid) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM ai_principals p LEFT JOIN users u ON u.uid=p.uid WHERE p.uid=? AND (u.uid IS NULL OR u.status='active')", Integer.class, uid) == 1;
    }
    void story(String site, String story) {
        if (jdbc.queryForObject("SELECT COUNT(*) FROM stories WHERE story_id=? AND site_id=?", Integer.class, story, site) != 1)
            throw new AiException(400, "AI_CONTEXT_MISMATCH");
    }
    void insert(Row r) {
        jdbc.update("INSERT INTO ai_question_requests(request_id,uid,client_request_id,fingerprint,context_id,chat_session_id,site_id,story_id,state,charge_state,quota_day,created_at,deadline_at,expires_at,retry_of_request_id) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                r.requestId(), r.uid(), r.clientRequestId(), r.fingerprint(), r.contextId(), r.chatSessionId(),
                r.siteId(), r.storyId(), r.state().name(), r.charge().name(), r.quotaDay(),
                r.createdAt(), r.deadlineAt(), r.expiresAt(), r.retryOfRequestId());
    }
    void state(Row r, State state, Status status, Charge charge, String delivery, String error) {
        jdbc.update("UPDATE ai_question_requests SET state=?,result_status=?,charge_state=?,delivery_id=?,error_code=? WHERE request_id=?",
                state.name(), status == null ? null : status.name(), charge.name(), delivery, error, r.requestId());
    }
    int daily(String uid, String day) {
        var values = jdbc.queryForList("SELECT charged+reserved AS n FROM ai_question_daily_usage WHERE uid=? AND day_key=?", uid, day);
        return values.isEmpty() ? 0 : ((Number)values.get(0).get("n")).intValue();
    }
    void reserve(String uid, String day) {
        jdbc.update("INSERT INTO ai_question_daily_usage(uid,day_key,reserved) VALUES(?,?,1) ON CONFLICT(uid,day_key) DO UPDATE SET reserved=reserved+1", uid, day);
    }
    void settle(Row r, boolean charge) {
        if (r.charge() == Charge.RESERVED || r.charge() == Charge.PENDING)
            jdbc.update("UPDATE ai_question_daily_usage SET reserved=reserved-1,charged=charged+? WHERE uid=? AND day_key=?", charge ? 1 : 0, r.uid(), r.quotaDay());
    }
    void refund(Row r) {
        if (r.charge() == Charge.CHARGED)
            jdbc.update("UPDATE ai_question_daily_usage SET charged=charged-1 WHERE uid=? AND day_key=?", r.uid(), r.quotaDay());
    }
    int minute(String uid, String after) {
        return jdbc.queryForObject("SELECT (SELECT COUNT(*) FROM ai_question_requests WHERE uid=? AND created_at>?) + (SELECT COUNT(*) FROM ai_summary_requests WHERE uid=? AND created_at>?)", Integer.class, uid, after, uid, after);
    }
    String oldestInMinute(String uid,String after) {
        return jdbc.queryForObject("SELECT MIN(created_at) FROM (SELECT created_at FROM ai_question_requests WHERE uid=? AND created_at>? UNION ALL SELECT created_at FROM ai_summary_requests WHERE uid=? AND created_at>?)",String.class,uid,after,uid,after);
    }
    int monthly(String month) {
        var values = jdbc.queryForList("SELECT attempts FROM ai_generation_monthly_usage WHERE month_key=?", month);
        return values.isEmpty() ? 0 : ((Number)values.get(0).get("attempts")).intValue();
    }
    void attempt(String id, String month, String now) {
        jdbc.update("INSERT INTO ai_generation_monthly_usage(month_key,attempts) VALUES(?,1) ON CONFLICT(month_key) DO UPDATE SET attempts=attempts+1", month);
        jdbc.update("INSERT INTO ai_generation_attempts(request_id,budget_month,started_at) VALUES(?,?,?)", id,month,now);
    }
    void finish(String id, String now, RagGateway.Execution result) {
        jdbc.update("UPDATE ai_generation_attempts SET finished_at=COALESCE(finished_at,?),generation_calls=COALESCE(?,generation_calls),embedding_calls=COALESCE(?,embedding_calls),total_tokens=COALESCE(?,total_tokens) WHERE request_id=?",
                now, result == null ? null : result.generationCalls(), result == null ? null : result.embeddingCalls(),
                result == null ? null : result.totalTokens(), id);
        if(result!=null && Integer.valueOf(0).equals(result.generationCalls()) && Integer.valueOf(0).equals(result.embeddingCalls())) {
            var months=jdbc.queryForList("SELECT budget_month FROM ai_generation_attempts WHERE request_id=? AND budget_refunded=0",id);
            if(!months.isEmpty()) {
                jdbc.update("UPDATE ai_generation_monthly_usage SET attempts=attempts-1 WHERE month_key=? AND attempts>0",months.get(0).get("budget_month"));
                jdbc.update("UPDATE ai_generation_attempts SET budget_refunded=1 WHERE request_id=?",id);
            }
        }
    }
    boolean retried(String id) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM ai_question_requests WHERE retry_of_request_id=?", Integer.class, id) != 0;
    }
    void retryAt(String id,String at) {jdbc.update("UPDATE ai_question_requests SET retry_at=? WHERE request_id=?",at,id);}
    String retryAt(String id) {return jdbc.queryForObject("SELECT retry_at FROM ai_question_requests WHERE request_id=?",String.class,id);}
    void purge(String now, String day, String month) {
        jdbc.update("DELETE FROM reports WHERE purge_at<=?",now);
        jdbc.update("DELETE FROM ai_summary_requests WHERE expires_at<=?",now);
        jdbc.update("DELETE FROM ai_question_requests WHERE expires_at<=?", now);
        jdbc.update("DELETE FROM ai_question_daily_usage WHERE day_key<?", day);
        jdbc.update("DELETE FROM ai_generation_monthly_usage WHERE month_key<?", month);
        jdbc.update("DELETE FROM ai_principals WHERE member_uid IS NULL AND NOT EXISTS (SELECT 1 FROM ai_question_requests r WHERE r.uid=ai_principals.uid) AND NOT EXISTS (SELECT 1 FROM ai_question_daily_usage d WHERE d.uid=ai_principals.uid) AND NOT EXISTS (SELECT 1 FROM reports r WHERE r.principal_uid=ai_principals.uid)");
    }
}
