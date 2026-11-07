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
 public List<String> pending() { return jdbc.queryForList("SELECT uid FROM account_deletions WHERE completed_at IS NULL ORDER BY requested_at LIMIT 100",String.class); }
 @Transactional public void complete(String uid, Instant now) {
  for(String table: List.of("reports","chat_summaries","collection","visits")) jdbc.update("DELETE FROM "+table+" WHERE uid = ?",uid);
  jdbc.update("DELETE FROM users WHERE uid = ?",uid);
  jdbc.update("UPDATE account_deletions SET completed_at = ?, attempts = attempts + 1 WHERE uid = ?",now.toString(),uid);
 }
 public void expireCompleted(Instant now) {
  jdbc.update("DELETE FROM account_deletions WHERE completed_at IS NOT NULL AND backup_deadline <= ?",now.toString());
 }
 public void failed(String uid) { jdbc.update("UPDATE account_deletions SET attempts = attempts + 1 WHERE uid = ?",uid); }
}
