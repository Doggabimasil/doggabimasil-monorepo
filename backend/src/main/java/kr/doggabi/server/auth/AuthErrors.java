package kr.doggabi.server.auth;

import kr.doggabi.server.common.ApiException;
import org.springframework.http.HttpStatus;

/** 공통 인증 판정 오류. 다른 기능의 개인 API도 같은 코드를 쓴다 (도감 명세 4.3 오류 표 참고). */
public final class AuthErrors {

	private AuthErrors() {
	}

	public static ApiException verificationUnavailable() {
		return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "AUTH_VERIFICATION_UNAVAILABLE",
				"인증 서버에 연결하지 못했어요. 잠시 후 다시 시도해 주세요.", true);
	}

	/** 토큰 없음·만료·변조 → 로그인 필요 상태로 이동 */
	public static ApiException required() {
		return new ApiException(HttpStatus.UNAUTHORIZED, "AUTH_REQUIRED", "로그인이 필요해요.");
	}

	/** Firebase 로그인은 했지만 서버 회원 등록(약관 동의)을 마치지 않음 → 동의 화면으로 이동 */
	public static ApiException registrationRequired() {
		return new ApiException(HttpStatus.FORBIDDEN, "AUTH_REGISTRATION_REQUIRED", "가입 동의를 마쳐 주세요.");
	}

	/** 이메일 가입자의 인증 메일 미확인 → 메일 인증 대기 화면으로 이동 (AUTH01) */
	public static ApiException emailNotVerified() {
		return new ApiException(HttpStatus.FORBIDDEN, "AUTH_EMAIL_NOT_VERIFIED", "이메일 인증을 마쳐 주세요.");
	}

	/** 삭제 요청 접수 후 → 개인 기능 차단 (AUTH04) */
	public static ApiException accountDeleting() {
		return new ApiException(HttpStatus.FORBIDDEN, "AUTH_ACCOUNT_DELETING", "삭제 요청이 접수된 계정이에요.");
	}

	/** 첫 출시는 Google·이메일만 지원 (NG04) */
	public static ApiException providerUnsupported() {
		return new ApiException(HttpStatus.FORBIDDEN, "AUTH_PROVIDER_UNSUPPORTED", "지원하지 않는 로그인 방식이에요.");
	}
}
