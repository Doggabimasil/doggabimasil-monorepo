package kr.doggabi.server.common;

/**
 * 공통 오류 응답 형식 (AI 상세 설계와 같은 형식).
 * retryAt은 다시 시도할 수 있는 시각(ISO-8601)이며, 정해진 시각이 없으면 null이다.
 */
public record ErrorResponse(String code, String message, boolean retryable, String retryAt) {
}
