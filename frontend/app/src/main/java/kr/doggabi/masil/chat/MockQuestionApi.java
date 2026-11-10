package kr.doggabi.masil.chat;

import java.util.Collections;

/**
 * 서버 개발 설정(app-development.json)이 없을 때 화면 분기를 확인하기 위한 모의 응답.
 * 실제 RAG 답변이 아니며 수신 확인(receipt)도 보내지 않는다.
 * 질문에 아래 단어가 있으면 해당 상태를 돌려준다.
 * "날씨" → 근거 부족, "부분" → 부분 답변, "거절" → 안전 거절, "명확" → 명확화,
 * "오류" → 처리 실패, "지연" → 응답 없음(15초 시간 초과), "한도" → 한도 초과
 */
public final class MockQuestionApi implements QuestionApi {

    private static final long DELAY_MS = 1_200;

    private final Scheduler scheduler;

    public MockQuestionApi(Scheduler scheduler) {
        this.scheduler = scheduler;
    }

    @Override
    public Call ask(QuestionRequest request, Callback callback) {
        Scheduler.Task task = request.question.contains("지연") ? null
                : scheduler.schedule(() -> callback.onResult(respond(request)), DELAY_MS);
        return new Call() {
            @Override
            public void stop() {
                if (task != null) task.cancel();
            }

            @Override
            public void cancel() {
                stop();
            }

            @Override
            public String requestId() {
                return null;
            }
        };
    }

    @Override
    public void acknowledge(QuestionResult result) {
    }

    @Override
    public void closeSession(String sessionId) {
    }

    @Override
    public void report(String answerId, String reason, String clientReportId, ReportCallback callback) {
        scheduler.schedule(callback::onReported, DELAY_MS);
    }

    private static QuestionResult respond(QuestionRequest request) {
        String id = request.clientRequestId;
        String q = request.question;
        if (q.contains("날씨")) return QuestionResult.of(id, AnswerStatus.INSUFFICIENT_EVIDENCE, null);
        if (q.contains("거절")) return QuestionResult.of(id, AnswerStatus.REFUSED, null);
        if (q.contains("명확")) return QuestionResult.of(id, AnswerStatus.NEEDS_CLARIFICATION, null);
        if (q.contains("오류")) return QuestionResult.of(id, AnswerStatus.FAILED, null);
        if (q.contains("한도")) return QuestionResult.of(id, AnswerStatus.RATE_LIMITED, null);
        AnswerSource source = new AnswerSource(
                "조선왕릉 소개",
                "국가유산청 궁능유적본부",
                "https://royal.khs.go.kr/ROYAL/contents/R106010000.do",
                "[모의 출처] 실제 근거 설명은 RAG 응답으로 교체됩니다.");
        AnswerStatus status = q.contains("부분") ? AnswerStatus.PARTIAL : AnswerStatus.ANSWERED;
        return new QuestionResult(id, null, status,
                "[모의 답변] 서버 개발 설정이 없어 모의 답변을 보여드려요. "
                        + "실제 답변은 검수 자료 기반 RAG 서버에 연결하면 표시됩니다.",
                Collections.singletonList(source), null, true, null, false);
    }
}
