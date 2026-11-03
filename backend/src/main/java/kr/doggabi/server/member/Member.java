package kr.doggabi.server.member;

/** users 테이블 한 행. 필수 동의 3개는 회원 행이 있다는 것 자체로 충족된다(age_confirmed=1, terms_version, agreed_at). */
public record Member(
		String uid,
		String nickname,
		String provider,
		String termsVersion,
		String agreedAt,
		boolean consentLocation,
		boolean consentNotification,
		String status,
		String createdAt) {

	public static final String STATUS_ACTIVE = "active";
	public static final String STATUS_DELETION_PENDING = "deletion_pending";

	public boolean isDeletionPending() {
		return STATUS_DELETION_PENDING.equals(status);
	}
}
