package kr.doggabi.masil.chat;

import java.util.UUID;

/**
 * 글자 질문 전송 규칙을 관리한다(질문 API v0.1.0).
 * - 공백 정리 후 1~500자
 * - 처리 중에는 새 전송을 막아 같은 질문이 두 번 나가지 않게 한다
 * - 최초 전송부터 15초 안에 결과가 없으면 시간 초과로 끝내고 늦게 온 결과는 버린다(서버 cancel로 바꾸지 않음)
 * - 6초가 지나면 지연 안내를 보조로 띄운다
 * - 실패 작업은 사용자 선택으로 1회만 재시도한다. 서버 작업이 있으면 새 clientRequestId + retryOfRequestId,
 *   서버 응답을 받지 못했으면 같은 clientRequestId로 다시 확인한다
 * - 글자·출처 표시 후 같은 결과에 receipt를 한 번 보낸다
 * - 이야기 전환·화면 종료(close) 뒤에는 결과를 버리고 세션을 닫는다
 */
public final class QuestionController {

    public static final int MAX_LENGTH = 500;
    public static final long TIMEOUT_MS = 15_000;
    public static final long SLOW_NOTICE_MS = 6_000;

    public enum SubmitResult { SENT, EMPTY, TOO_LONG, INVALID, BUSY, CLOSED }

    public interface Listener {
        default void onRequestStarted(QuestionRequest request, boolean retry) { }

        void onSendingChanged(boolean sending);

        /** 6초 이상 기다리는 중. */
        void onSlow();

        void onResult(QuestionResult result, boolean canRetry);
    }

    private final QuestionApi api;
    private final Scheduler scheduler;
    private final Listener listener;
    private final String siteId;
    private final String storyId;
    /** 질문을 보내는 순간의 답변 언어(한국어는 null). 대화 도중 앱 언어를 바꾸면 다음 질문부터 따른다. */
    private final java.util.function.Supplier<String> language;
    private final String sessionId = UUID.randomUUID().toString();
    private final String contextId = UUID.randomUUID().toString();

    private QuestionRequest current;
    private QuestionApi.Call call;
    private Scheduler.Task timeout;
    private Scheduler.Task slowNotice;
    private boolean retryUsed;
    private QuestionRequest failedRequest;
    private QuestionResult failedResult;
    private QuestionResult acknowledged;
    private boolean closed;

    public QuestionController(QuestionApi api, Scheduler scheduler, Listener listener,
                              String siteId, String storyId) {
        this(api, scheduler, listener, siteId, storyId, () -> null);
    }

    public QuestionController(QuestionApi api, Scheduler scheduler, Listener listener,
                              String siteId, String storyId, java.util.function.Supplier<String> language) {
        this.language = language;
        this.api = api;
        this.scheduler = scheduler;
        this.listener = listener;
        this.siteId = siteId;
        this.storyId = storyId;
    }

    // 도감 대화 요약 미리보기에 같은 대화 문맥을 넘긴다 (지훈 · collection/CollectionSaver). 읽기 전용.
    public String contextId() { return contextId; }
    public String sessionId() { return sessionId; }
    public String siteId() { return siteId; }
    public String storyId() { return storyId; }

    /** 앞뒤 공백을 지우고 연속 공백·줄바꿈을 한 칸으로 줄인다. */
    public static String normalize(String raw) {
        if (raw == null) return "";
        StringBuilder out = new StringBuilder();
        boolean gap = false;
        for (int i = 0; i < raw.length();) {
            int cp = raw.codePointAt(i); i += Character.charCount(cp);
            if (Character.isWhitespace(cp) || Character.isSpaceChar(cp)) {
                gap = out.length() > 0;
            } else {
                if (gap) out.append(' ');
                out.appendCodePoint(cp); gap = false;
            }
        }
        return out.toString();
    }

    public static SubmitResult validate(String raw) {
        String value = normalize(raw);
        if (value.isEmpty()) return SubmitResult.EMPTY;
        if (value.codePointCount(0, value.length()) > MAX_LENGTH) return SubmitResult.TOO_LONG;
        if (value.codePoints().anyMatch(Character::isISOControl)) return SubmitResult.INVALID;
        return SubmitResult.SENT;
    }

    public boolean isSending() {
        return current != null;
    }

    public SubmitResult submit(String rawQuestion) {
        if (closed) return SubmitResult.CLOSED;
        if (isSending()) return SubmitResult.BUSY;
        SubmitResult validity = validate(rawQuestion);
        if (validity != SubmitResult.SENT) return validity;
        String question = normalize(rawQuestion);

        retryUsed = false;
        failedRequest = null;
        failedResult = null;
        send(new QuestionRequest(siteId, storyId, sessionId, contextId,
                UUID.randomUUID().toString(), question, null, language.get()));
        return SubmitResult.SENT;
    }

    /** 마지막 실패 작업을 한 번만 다시 보낸다. */
    public boolean retry() {
        if (closed || isSending() || failedRequest == null || retryUsed) return false;
        retryUsed = true;
        QuestionRequest base = failedRequest;
        String failedId = failedResult.requestId;
        failedRequest = null;
        failedResult = null;
        if (failedId == null) {
            send(base);
        } else {
            // 재시도는 처음 보낸 질문과 같은 작업이므로 그때의 언어를 그대로 쓴다.
            send(new QuestionRequest(base.siteId, base.storyId, base.sessionId, base.contextId,
                    UUID.randomUUID().toString(), base.question, failedId, base.language));
        }
        return true;
    }

    /** 사용자가 처리 중인 질문을 취소한다. 서버에도 cancel을 보내고 늦은 결과는 버린다. */
    public void cancel() {
        if (current == null) return;
        String clientRequestId = current.clientRequestId;
        // Invalidate first: transport cancellation may synchronously call back.
        current = null;
        if (call != null) call.cancel();
        finish();
        listener.onResult(QuestionResult.of(clientRequestId, AnswerStatus.CANCELLED, null), false);
    }

    /** 이야기 전환·화면 종료. 진행 중 결과를 버리고 세션 원문 폐기를 알린다. */
    public void close() {
        if (closed) return;
        closed = true;
        if (current != null) {
            if (call != null) call.stop();
            finish();
        }
        api.closeSession(sessionId);
    }

    /** 화면이 글자·출처를 표시한 뒤 부른다. 음성 성공을 기다리지 않는다. */
    public void acknowledge(QuestionResult result) {
        if (closed || result == acknowledged || !result.needsReceipt()) return;
        acknowledged = result;
        api.acknowledge(result);
    }

    private void send(QuestionRequest request) {
        current = request;
        listener.onRequestStarted(request, retryUsed);
        listener.onSendingChanged(true);
        timeout = scheduler.schedule(() -> {
            if (current != request) return;
            String requestId = call == null ? null : call.requestId();
            current = null;
            if (call != null) call.stop();
            deliver(new QuestionResult(request.clientRequestId, requestId, AnswerStatus.TIMED_OUT,
                    null, null, null, false, "APP_TIMEOUT", true), request);
        }, TIMEOUT_MS);
        slowNotice = scheduler.schedule(() -> {
            if (current == request) listener.onSlow();
        }, SLOW_NOTICE_MS);
        QuestionApi.Call started = api.ask(request, result -> {
            // 시간 초과·취소·새 요청·화면 종료 이후 도착한 결과는 표시하지 않는다.
            if (closed || current != request || !request.clientRequestId.equals(result.clientRequestId)) return;
            deliver(result, request);
        });
        if (current == request) call = started;
    }

    private void deliver(QuestionResult result, QuestionRequest request) {
        finish();
        boolean canRetry = result.status.isRetryable() && result.retryable && !retryUsed;
        failedRequest = canRetry ? request : null;
        failedResult = canRetry ? result : null;
        listener.onResult(result, canRetry);
    }

    private void finish() {
        if (timeout != null) timeout.cancel();
        if (slowNotice != null) slowNotice.cancel();
        timeout = null;
        slowNotice = null;
        call = null;
        current = null;
        listener.onSendingChanged(false);
    }
}
