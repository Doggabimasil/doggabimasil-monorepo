package kr.doggabi.server.ai;

final class AiException extends RuntimeException {
    final int http;
    final String code;
    final String retryAt;
    AiException(int http, String code) { this(http, code, null); }
    AiException(int http, String code, String retryAt) {
        super(code); this.http = http; this.code = code; this.retryAt = retryAt;
    }
    AiTypes.Error error() {
        String message = switch (code) {
            case "AUTH_REQUIRED" -> "이용자 정보를 확인하지 못했어요. 다시 연결해 주세요.";
            case "AUTH_EMAIL_NOT_VERIFIED" -> "이메일 인증을 완료해 주세요.";
            case "AUTH_ACCOUNT_DELETING" -> "탈퇴 처리 중인 계정이에요.";
            case "AUTH_MEMBER_REQUIRED" -> "회원 등록을 완료해 주세요.";
            case "AI_SUMMARY_PREVIEW_INVALID" -> "요약 미리보기가 만료되거나 무효가 됐어요. 이야기만 저장하거나 새 요약을 선택해 주세요.";
            case "AI_SUMMARY_NO_VALID_ANSWERS" -> "요약할 수 있는 답변이 없어요. 이야기만 저장할 수 있어요.";
            case "AI_SUMMARY_DAILY_LIMIT" -> "오늘의 요약 생성 한도에 도달했어요. 이야기만 저장할 수 있어요.";
            case "AI_ANSWER_NOT_FOUND" -> "신고할 답변을 찾을 수 없어요.";
            case "AI_ANSWER_ALREADY_REPORTED" -> "이미 신고한 답변이에요.";
            case "AI_INVALID_REPORT" -> "신고 사유를 확인해 주세요.";
            case "AI_NOT_ON_SITE" -> "장소에 도착하면 질문할 수 있어요.";
            case "AI_PRESENCE_UNVERIFIED" -> "현재 위치를 정확히 확인하지 못했어요.";
            case "AI_LOCATION_CONSENT_REQUIRED" -> "현장 질문은 위치기반서비스 이용약관에 동의한 뒤 할 수 있어요.";
            case "AI_INVALID_QUESTION" -> "질문과 요청 형식을 확인해 주세요.";
            case "AI_CONTEXT_MISMATCH", "AI_CONTEXT_UNAVAILABLE" -> "대화 문맥을 확인할 수 없어요. 필요한 내용을 다시 질문해 주세요.";
            case "AI_REQUEST_ID_REUSED" -> "같은 요청 ID로 다른 질문을 보낼 수 없어요.";
            case "AI_REQUEST_IN_PROGRESS" -> "이전 질문의 처리가 끝난 뒤 다시 시도해 주세요.";
            case "AI_RATE_LIMIT", "AI_DAILY_LIMIT", "AI_MONTHLY_LIMIT" -> "이용 한도에 도달했어요.";
            case "AI_REQUEST_NOT_FOUND" -> "요청을 찾을 수 없어요.";
            case "AI_RETRY_EXHAUSTED" -> "이 작업의 재시도는 종료됐어요.";
            case "AI_SOURCE_VALIDATION_FAILED" -> "답변의 출처를 검증하지 못했어요.";
            case "AI_TIMEOUT" -> "답변 시간이 초과됐어요.";
            case "AI_RESULT_UNAVAILABLE" -> "답변을 복구할 수 없어요. 질문 횟수는 차감하지 않아요.";
            case "AI_INVALID_RECEIPT" -> "수신 확인 정보를 확인해 주세요.";
            case "AI_BODY_TOO_LARGE" -> "요청 내용이 너무 커요.";
            case "AI_PROVIDER_UNAVAILABLE" -> "AI 제공 서버가 일시적으로 혼잡해요. 잠시 후 다시 시도해 주세요.";
            case "AI_PROVIDER_RATE_LIMITED" -> "AI 제공 서비스의 이용 한도에 도달했어요. 잠시 후 다시 시도해 주세요.";
            case "AI_PROVIDER_FAILED" -> "답변을 처리하지 못했어요.";
            case "AI_SERVER_BUSY" -> "서버가 혼잡해요. 잠시 후 다시 시도해 주세요.";
            default -> "아직 연결 준비가 완료되지 않았어요.";
        };
        boolean retryable = code.equals("AI_PROVIDER_FAILED") || code.equals("AI_PROVIDER_UNAVAILABLE") || code.equals("AI_PROVIDER_RATE_LIMITED") || code.equals("AI_TIMEOUT") || code.equals("AI_SERVER_BUSY")
                || code.equals("AI_SOURCE_VALIDATION_FAILED") || code.equals("AI_RESULT_UNAVAILABLE");
        return new AiTypes.Error(code, message, retryable, retryAt);
    }
}
