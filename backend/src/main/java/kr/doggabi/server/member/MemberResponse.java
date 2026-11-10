package kr.doggabi.server.member;

import kr.doggabi.server.auth.VerifiedToken;

/**
 * 내 회원 정보. emailVerified는 서버 DB가 아니라 이번 요청의 토큰 기준이며,
 * 앱은 이메일 가입자가 false면 메일 인증 대기 화면으로 보낸다.
 */
public record MemberResponse(
		String uid,
		String nickname,
		String provider,
		boolean emailVerified,
		String status,
		String termsVersion,
		String agreedAt,
		Consents consents) {

	public record Consents(boolean location, boolean notification) {
	}

	public static MemberResponse of(Member member, VerifiedToken token) {
		return new MemberResponse(member.uid(), member.nickname(), member.provider(), token.emailVerified(),
				member.status(), member.termsVersion(), member.agreedAt(),
				new Consents(member.consentLocation(), member.consentNotification()));
	}
}
