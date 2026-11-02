package kr.doggabi.app.chat;

/** 공통 연결 계약의 응답 상태. 서버 필드 이름은 민섭 API 확정 시 맞춘다. */
public enum AnswerStatus {
    ANSWERED,
    PARTIAL,
    INSUFFICIENT_EVIDENCE,
    SAFETY_REFUSAL,
    CLARIFICATION,
    FAILED,
    RATE_LIMITED,
    AUTH_REQUIRED,
    CANCELLED;

    /** 답변 본문과 출처를 보여주고 음성 대상이 되는 상태. */
    public boolean hasAnswer() {
        return this == ANSWERED || this == PARTIAL;
    }

    /** 사용자가 같은 질문을 수동 재시도할 수 있는 상태. */
    public boolean isRetryable() {
        return this == FAILED;
    }
}
