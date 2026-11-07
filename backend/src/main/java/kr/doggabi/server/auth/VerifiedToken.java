package kr.doggabi.server.auth;

/**
 * 검증된 Firebase ID 토큰에서 꺼낸 값. 회원 식별은 항상 uid로 하며, 요청 본문의 사용자 ID는 쓰지 않는다.
 *
 * @param provider "google" · "email" (그 밖의 로그인 방식은 null)
 * @param name     Google 계정 이름 (없으면 null)
 */
public record VerifiedToken(String uid, String email, boolean emailVerified, String provider, String name, long authenticatedAt) {
 public VerifiedToken(String uid, String email, boolean emailVerified, String provider, String name) { this(uid,email,emailVerified,provider,name,0); }

	public static final String PROVIDER_GOOGLE = "google";
	public static final String PROVIDER_EMAIL = "email";

	public boolean isEmailProvider() {
		return PROVIDER_EMAIL.equals(provider);
	}

	public boolean isMembershipProvider() {
		return PROVIDER_GOOGLE.equals(provider) || PROVIDER_EMAIL.equals(provider);
	}
}
