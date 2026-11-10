package kr.doggabi.masil.chat;

/** A release without a configured backend fails visibly instead of returning mock history facts. */
public final class UnavailableQuestionApi implements QuestionApi {
    private final Scheduler scheduler;
    public UnavailableQuestionApi(Scheduler scheduler) { this.scheduler = scheduler; }
    @Override public Call ask(QuestionRequest request, Callback callback) {
        Scheduler.Task task = scheduler.schedule(() -> callback.onResult(new QuestionResult(
                request.clientRequestId, null, AnswerStatus.AUTH_REQUIRED, null, null, null,
                false, "AUTH_NOT_CONFIGURED", false)), 0);
        return new Call() {
            public void stop() { task.cancel(); }
            public void cancel() { task.cancel(); }
            public String requestId() { return null; }
        };
    }
    @Override public void acknowledge(QuestionResult result) { }
    @Override public void closeSession(String sessionId) { }
    @Override public void report(String answerId, String reason, String clientReportId, ReportCallback callback) {
        scheduler.schedule(() -> callback.onReportFailed(false), 0);
    }
}
