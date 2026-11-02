package kr.doggabi.app.chat;

import java.util.UUID;

/**
 * 글자 질문 전송 규칙을 관리한다.
 * - 공백 정리 후 1~500자
 * - 처리 중에는 새 전송을 막아 같은 질문이 두 번 나가지 않게 한다
 * - 15초 안에 결과가 없으면 실패로 확정하고 늦게 온 결과는 버린다
 * - 실패한 작업은 같은 요청 ID로 수동 1회만 재시도한다
 * - 이야기 변경·화면 종료 후 도착한 이전 결과는 버린다
 */
public final class QuestionController {

    public static final int MAX_LENGTH = 500;
    public static final long TIMEOUT_MS = 15_000;

    public enum SubmitResult { SENT, EMPTY, TOO_LONG, BUSY }

    public interface Listener {
        void onSendingChanged(boolean sending);

        void onResult(QuestionResult result, boolean canRetry);
    }

    private final QuestionApi api;
    private final Scheduler scheduler;
    private final Listener listener;
    private final String siteId;
    private final String storyId;
    private final String sessionId = UUID.randomUUID().toString();

    private QuestionRequest current;
    private QuestionApi.Call call;
    private Scheduler.Task timeout;
    private boolean retryUsed;
    private QuestionRequest failed;

    public QuestionController(QuestionApi api, Scheduler scheduler, Listener listener,
                              String siteId, String storyId) {
        this.api = api;
        this.scheduler = scheduler;
        this.listener = listener;
        this.siteId = siteId;
        this.storyId = storyId;
    }

    /** 앞뒤 공백을 지우고 연속 공백·줄바꿈을 한 칸으로 줄인다. */
    public static String normalize(String raw) {
        return raw == null ? "" : raw.trim().replaceAll("\\s+", " ");
    }

    public boolean isSending() {
        return current != null;
    }

    public SubmitResult submit(String rawQuestion) {
        if (isSending()) return SubmitResult.BUSY;
        String question = normalize(rawQuestion);
        if (question.isEmpty()) return SubmitResult.EMPTY;
        if (question.codePointCount(0, question.length()) > MAX_LENGTH) return SubmitResult.TOO_LONG;

        retryUsed = false;
        failed = null;
        send(new QuestionRequest(siteId, storyId, sessionId,
                UUID.randomUUID().toString(), question));
        return SubmitResult.SENT;
    }

    /** 마지막 실패 작업을 같은 요청 ID로 한 번만 다시 보낸다. */
    public boolean retry() {
        if (isSending() || failed == null || retryUsed) return false;
        retryUsed = true;
        QuestionRequest request = failed;
        failed = null;
        send(request);
        return true;
    }

    /** 사용자가 취소하거나 화면·이야기를 떠날 때 진행 중 요청을 끝낸다. */
    public void cancel() {
        if (current == null) return;
        if (call != null) call.cancel();
        finish();
    }

    private void send(QuestionRequest request) {
        current = request;
        listener.onSendingChanged(true);
        timeout = scheduler.schedule(() -> {
            if (current != request) return;
            if (call != null) call.cancel();
            deliver(QuestionResult.of(request.requestId, AnswerStatus.FAILED, null), request);
        }, TIMEOUT_MS);
        call = api.ask(request, result -> {
            // 시간 초과·취소·새 요청 이후 도착한 결과는 표시하지 않는다.
            if (current != request || !request.requestId.equals(result.requestId)) return;
            deliver(result, request);
        });
    }

    private void deliver(QuestionResult result, QuestionRequest request) {
        finish();
        boolean canRetry = result.status.isRetryable() && !retryUsed;
        failed = result.status.isRetryable() ? request : null;
        listener.onResult(result, canRetry);
    }

    private void finish() {
        if (timeout != null) timeout.cancel();
        timeout = null;
        call = null;
        current = null;
        listener.onSendingChanged(false);
    }
}
