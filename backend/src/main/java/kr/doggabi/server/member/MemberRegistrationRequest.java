package kr.doggabi.server.member;

/**
 * 회원 등록 요청. 제공사(Google·이메일)와 UID는 토큰에서 정하므로 본문에 받지 않는다.
 * 위치는 기기 안에서만 쓰므로 위치기반서비스 이용약관 동의를 받지 않는다. 옛 앱이 보내는 locationAgreed는 무시한다.
 *
 * @param nickname           이메일 가입은 필수. Google 가입은 비우면 Google 계정 이름을 쓴다.
 * @param termsVersion       앱이 보여 준 약관 버전
 * @param ageConfirmed       [필수] 만 14세 이상
 * @param serviceTermsAgreed [필수] 서비스 이용약관
 * @param privacyAgreed      [필수] 개인정보 수집·이용
 * @param notificationAgreed [선택] 새 이야기 알림 받기
 */
public record MemberRegistrationRequest(
		String nickname,
		String termsVersion,
		Boolean ageConfirmed,
		Boolean serviceTermsAgreed,
		Boolean privacyAgreed,
		Boolean notificationAgreed) {
}
