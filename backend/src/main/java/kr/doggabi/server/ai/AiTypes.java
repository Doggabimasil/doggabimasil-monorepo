package kr.doggabi.server.ai;

import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.util.List;

public final class AiTypes {
    private AiTypes() {}
    private static final DateTimeFormatter UTC = new DateTimeFormatterBuilder().appendInstant(3).toFormatter();
    static String time(Instant value) { return UTC.format(value); }
    enum State { PROCESSING, DELIVERY_PENDING, COMPLETED, CANCELLED, TIMED_OUT, FAILED, RESULT_UNAVAILABLE }
    enum Status { ANSWERED, PARTIAL, INSUFFICIENT_EVIDENCE, REFUSED, NEEDS_CLARIFICATION }
    enum Charge { RESERVED, PENDING, CHARGED, NOT_CHARGED }
    public record Error(String code, String message, boolean retryable, String retryAt) {}
    public record Source(String sourceId, List<String> chunkIds, String title, String publisher,
                         String url, String evidence) {}
    /** Answer languages. A request without the field is Korean, exactly as before. */
    static final java.util.Set<String> LANGUAGES = java.util.Set.of("ko", "en", "zh-CN");
    public record Result(String answerId, Status status, String text, List<Source> sources,
                         boolean voiceEligible, boolean summaryEligible, String contentVersion, String language) {
        public Result(String answerId, Status status, String text, List<Source> sources,
                      boolean voiceEligible, boolean summaryEligible, String contentVersion) {
            this(answerId, status, text, sources, voiceEligible, summaryEligible, contentVersion, "ko");
        }
    }
    public record View(String requestId, String contextId, String chatSessionId, String siteId,
                       String storyId, State state, Result result, String deliveryId,
                       Charge questionCharge, String deadlineAt, Error error) {}
    record Turn(String answerId, String question, String answer) {}
    record Question(String clientRequestId, String contextId, String chatSessionId, String siteId,
                    String storyId, String question, List<String> recentAnswerIds, String retryOfRequestId,
                    String language) {
        Question(String clientRequestId, String contextId, String chatSessionId, String siteId,
                 String storyId, String question, List<String> recentAnswerIds, String retryOfRequestId) {
            this(clientRequestId, contextId, chatSessionId, siteId, storyId, question, recentAnswerIds, retryOfRequestId, "ko");
        }
    }
    record Row(String requestId, String uid, String clientRequestId, String fingerprint,
               String contextId, String chatSessionId, String siteId, String storyId, State state,
               Status status, Charge charge, String deliveryId, String quotaDay, String createdAt,
               String deadlineAt, String expiresAt, String retryOfRequestId, String errorCode) {}
}
