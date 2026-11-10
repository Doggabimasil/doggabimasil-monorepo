package kr.doggabi.server.member;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public class MemberRepository {

	private static final RowMapper<Member> MAPPER = (rs, rowNum) -> new Member(
			rs.getString("uid"),
			rs.getString("nickname"),
			rs.getString("provider"),
			rs.getString("terms_version"),
			rs.getString("agreed_at"),
			rs.getInt("consent_location") == 1,
			rs.getInt("consent_notification") == 1,
			rs.getString("status"),
			rs.getString("created_at"));

	private final JdbcTemplate jdbc;

	public MemberRepository(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	public boolean hasDeletionRequest(String uid) {
 return jdbc.queryForObject("SELECT COUNT(*) FROM account_deletions WHERE uid = ?",Integer.class,uid)>0;
 }
 public Optional<Member> findByUid(String uid) {
		return jdbc.query("SELECT * FROM users WHERE uid = ?", MAPPER, uid).stream().findFirst();
	}

	/**
	 * 같은 UID가 이미 있으면 아무것도 바꾸지 않는다(재로그인·재시도로 회원 행·동의일이 바뀌지 않게).
	 *
	 * @return 새로 만들었으면 true
	 */
	public boolean insertIfAbsent(String uid, String nickname, String provider, String termsVersion,
			String agreedAt, boolean consentLocation, boolean consentNotification) {
		int inserted = jdbc.update("""
				INSERT INTO users (uid, nickname, provider, terms_version, agreed_at, age_confirmed,
				                   consent_location, consent_notification)
				VALUES (?, ?, ?, ?, ?, 1, ?, ?)
				ON CONFLICT (uid) DO NOTHING""",
				uid, nickname, provider, termsVersion, agreedAt,
				consentLocation ? 1 : 0, consentNotification ? 1 : 0);
		return inserted == 1;
	}
}
