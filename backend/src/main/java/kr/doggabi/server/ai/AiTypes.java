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
    public record Result(String answerId, Status status, String text, List<Source> sources,
                         boolean voiceEligible, boolean summaryEligible, String contentVersion) {}
    public record View(String requestId, String contextId, String chatSessionId, String siteId,
                       String storyId, State state, Result result, String deliveryId,
                       Charge questionCharge, String deadlineAt, Error error) {}
    record Turn(String answerId, String question, String answer) {}
    record Presence(double latitude, double longitude, double accuracyMeters, Instant measuredAt) {}
    record Question(String clientRequestId, String contextId, String chatSessionId, String siteId,
                    String storyId, String question, List<String> recentAnswerIds, String retryOfRequestId) {}
    record Row(String requestId, String uid, String clientRequestId, String fingerprint,
               String contextId, String chatSessionId, String siteId, String storyId, State state,
               Status status, Charge charge, String deliveryId, String quotaDay, String createdAt,
               String deadlineAt, String expiresAt, String retryOfRequestId, String errorCode) {}
}
