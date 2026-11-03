package kr.doggabi.server.auth;

/** Firebase ID 토큰 검증. 테스트에서는 가짜 구현으로 바꿔 쓴다. */
public interface TokenVerifier {

	/**
	 * @throws InvalidTokenException 만료·변조·형식 오류 등으로 믿을 수 없는 토큰
	 */
	VerifiedToken verify(String idToken);

	class VerificationUnavailableException extends RuntimeException {
		public VerificationUnavailableException(Throwable cause) {
			super("Firebase verification temporarily unavailable", cause);
		}
	}

	class InvalidTokenException extends RuntimeException {
		public InvalidTokenException(String message, Throwable cause) {
			super(message, cause);
		}
	}
}
