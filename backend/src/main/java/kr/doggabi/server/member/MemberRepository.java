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

	Optional<MemberProfileController.Profile> profile(String uid) {
		return jdbc.query("SELECT nickname, profile_image FROM users WHERE uid = ? AND status = 'active'", (rs, row) -> {
			byte[] bytes = rs.getBytes("profile_image");
			return new MemberProfileController.Profile(rs.getString("nickname"),
					bytes == null ? null : java.util.Base64.getEncoder().encodeToString(bytes));
		}, uid).stream().findFirst();
	}

	boolean updateProfile(String uid, String nickname, byte[] image) {
		return jdbc.update("""
				UPDATE users SET nickname = ?, profile_image = ?
				WHERE uid = ? AND status = 'active'
				AND NOT EXISTS (SELECT 1 FROM account_deletions WHERE uid = ?)
				""", nickname, image, uid, uid) == 1;
	}

	/**
	 * 가입 뒤 위치기반서비스 이용약관 선택 동의를 바꾼다(AI 현장 질문 직전 동의·철회).
	 * 탈퇴 대기 계정은 바꾸지 않는다.
	 *
	 * @return 바꿨으면 true
	 */
	public boolean updateLocationConsent(String uid, boolean agreed) {
		return jdbc.update("""
				UPDATE users SET consent_location = ?
				WHERE uid = ? AND status = 'active'
				AND NOT EXISTS (SELECT 1 FROM account_deletions WHERE uid = ?)
				""", agreed ? 1 : 0, uid, uid) == 1;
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
