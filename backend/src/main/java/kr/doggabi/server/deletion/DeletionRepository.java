package kr.doggabi.server.deletion;
import java.time.Instant;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
@Repository
public class DeletionRepository {
 private final JdbcTemplate jdbc;
 public DeletionRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }
 public record Job(String uid, String requestedAt, String activeDeadline, String backupDeadline) {}
 public Job find(String uid) {
  return jdbc.query("SELECT * FROM account_deletions WHERE uid = ?", (rs,n) -> new Job(rs.getString("uid"),rs.getString("requested_at"),rs.getString("active_deadline"),rs.getString("backup_deadline")),uid).stream().findFirst().orElse(null);
 }
 @Transactional public Job request(String uid, Instant now) {
  jdbc.update("INSERT INTO account_deletions(uid, requested_at, active_deadline, backup_deadline) VALUES (?, ?, ?, ?) ON CONFLICT(uid) DO NOTHING",uid,now.toString(),now.plusSeconds(7*86400).toString(),now.plusSeconds(30*86400).toString());
  jdbc.update("UPDATE users SET status = 'deletion_pending', deletion_requested_at = (SELECT requested_at FROM account_deletions WHERE uid = ?) WHERE uid = ?",uid,uid);
  return find(uid);
 }
 @Transactional
 public boolean cancel(String uid, Instant now, long authenticatedAt) {
  int removed = jdbc.update("""
      DELETE FROM account_deletions
      WHERE uid = ? AND completed_at IS NULL AND attempts = 0
        AND julianday(?) < julianday(active_deadline)
        AND unixepoch(requested_at) <= ?
      """, uid, now.toString(), authenticatedAt);
  if (removed == 0) return false;
  int restored = jdbc.update("""
      UPDATE users SET status = 'active', deletion_requested_at = NULL
      WHERE uid = ? AND status = 'deletion_pending'
      """, uid);
  if (restored != 1) throw new IllegalStateException("Pending member missing");
  return true;
 }

 public List<String> due(Instant now) {
  return jdbc.queryForList("""
      SELECT uid FROM account_deletions WHERE completed_at IS NULL
        AND julianday(active_deadline) <= julianday(?)
      ORDER BY attempts, requested_at LIMIT 100
      """, String.class, now.toString());
 }

 public boolean beginAttempt(String uid, Instant now) {
  return jdbc.update("""
      UPDATE account_deletions SET attempts = attempts + 1
      WHERE uid = ? AND completed_at IS NULL AND julianday(active_deadline) <= julianday(?)
      """, uid, now.toString()) == 1;
 }
 @Transactional public void complete(String uid, Instant now) {
  for(String table: List.of("reports","chat_summaries","collection")) jdbc.update("DELETE FROM "+table+" WHERE uid = ?",uid);
  // 가입 이메일 인증 기록은 uid가 아니라 claimed_uid로 회원과 연결된다(email_verification_codes는 users FK로 함께 삭제).
  jdbc.update("DELETE FROM signup_email_challenges WHERE claimed_uid = ?",uid);
  jdbc.update("DELETE FROM users WHERE uid = ?",uid);
  jdbc.update("UPDATE account_deletions SET completed_at = ? WHERE uid = ?",now.toString(),uid);
 }
 public void expireCompleted(Instant now) {
  jdbc.update("DELETE FROM account_deletions WHERE completed_at IS NOT NULL AND backup_deadline <= ?",now.toString());
 }
}
