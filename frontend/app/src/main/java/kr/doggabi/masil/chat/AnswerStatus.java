package kr.doggabi.masil.chat;

/**
 * 화면이 구분하는 질문 결과. 앞의 다섯 개는 질문 API v0.1.0 result.status와 같은 이름이고,
 * 나머지는 작업 상태(state)·HTTP 오류를 화면 분기용으로 묶은 값이다.
 */
public enum AnswerStatus {
    ANSWERED,
    PARTIAL,
    INSUFFICIENT_EVIDENCE,
    REFUSED,
    NEEDS_CLARIFICATION,
    FAILED,
    TIMED_OUT,
    RESULT_UNAVAILABLE,
    RATE_LIMITED,
    AUTH_REQUIRED,
    NOT_ON_SITE,
    LOCATION_UNVERIFIED,
    LOCATION_NOT_CONFIGURED,
    /** 위치기반서비스 이용약관 동의 전: 위치를 보내지 않고 동의 화면으로 안내한다. */
    LOCATION_CONSENT_REQUIRED,
    CANCELLED;

    /** 서버 result.status 문자열을 바꾼다. 모르는 값은 정상 답처럼 보이지 않게 실패로 둔다. */
    public static AnswerStatus fromResult(String status) {
        if (status == null) return FAILED;
        switch (status) {
            case "ANSWERED":
                return ANSWERED;
            case "PARTIAL":
                return PARTIAL;
            case "INSUFFICIENT_EVIDENCE":
                return INSUFFICIENT_EVIDENCE;
            case "REFUSED":
                return REFUSED;
            case "NEEDS_CLARIFICATION":
                return NEEDS_CLARIFICATION;
            default:
                return FAILED;
        }
    }

    /** 답변 본문과 출처를 보여주고 음성 대상이 되는 상태. */
    public boolean hasAnswer() {
        return this == ANSWERED || this == PARTIAL;
    }

    /** 작업 실패로 끝나 사용자가 수동 1회 재시도를 고를 수 있는 상태. 서버 retryable도 함께 본다. */
    public boolean isRetryable() {
        return this == FAILED || this == TIMED_OUT || this == RESULT_UNAVAILABLE;
    }
}
