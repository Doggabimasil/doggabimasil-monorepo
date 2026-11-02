package kr.doggabi.masil.auth;

/**
 * 가입 동의 결과. 필수 3개(만 14세 이상 · 서비스 이용약관 · 개인정보 수집·이용)는 동의해야만 만들어지고,
 * 선택 2개(위치기반서비스 이용약관 · 새 이야기 알림)만 값으로 남긴다.
 */
public final class Consents {

	/** 동의한 약관 버전. 약관 본문이 확정되면 함께 올린다. */
	public static final String TERMS_VERSION = "draft-2026-11";

	public final boolean location;
	public final boolean notification;

	public Consents(boolean location, boolean notification) {
		this.location = location;
		this.notification = notification;
	}
}
