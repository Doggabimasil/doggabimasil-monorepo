package kr.doggabi.server.member;

import kr.doggabi.server.auth.VerifiedToken;
import java.time.Instant;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;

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
		Consents consents,
		Long meetingDays) {
	private static final ZoneId KST = ZoneId.of("Asia/Seoul");


	public record Consents(boolean location, boolean notification) {
	}

	public static MemberResponse of(Member member, VerifiedToken token) {
		return from(member, token, null);
	}

	public static MemberResponse of(Member member, VerifiedToken token, Instant now) {
		var registrationDate = Instant.parse(member.createdAt()).atZone(KST).toLocalDate();
		var today = now.atZone(KST).toLocalDate();
		return from(member, token, Math.max(1, ChronoUnit.DAYS.between(registrationDate, today) + 1));
	}

	private static MemberResponse from(Member member, VerifiedToken token, Long meetingDays) {
		return new MemberResponse(member.uid(), member.nickname(), member.provider(), token.emailVerified(),
				member.status(), member.termsVersion(), member.agreedAt(),
				new Consents(member.consentLocation(), member.consentNotification()), meetingDays);
	}
}
