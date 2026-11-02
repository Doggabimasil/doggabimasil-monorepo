package kr.doggabi.app.chat;

import java.util.Collections;

/**
 * 민섭 RAG API가 나오기 전 화면 상태를 확인하기 위한 모의 응답.
 * 질문에 아래 단어가 있으면 해당 상태를 돌려준다.
 * "날씨" → 근거 부족, "오류" → 처리 실패, "지연" → 응답 없음(15초 시간 초과), "한도" → 한도 초과
 */
public final class MockQuestionApi implements QuestionApi {

    private static final long DELAY_MS = 1_200;

    private final Scheduler scheduler;

    public MockQuestionApi(Scheduler scheduler) {
        this.scheduler = scheduler;
    }

    @Override
    public Call ask(QuestionRequest request, Callback callback) {
        if (request.question.contains("지연")) {
            return () -> { };
        }
        Scheduler.Task task = scheduler.schedule(
                () -> callback.onResult(respond(request)), DELAY_MS);
        return task::cancel;
    }

    private static QuestionResult respond(QuestionRequest request) {
        String id = request.requestId;
        String q = request.question;
        if (q.contains("날씨")) {
            return QuestionResult.of(id, AnswerStatus.INSUFFICIENT_EVIDENCE, null);
        }
        if (q.contains("오류")) {
            return QuestionResult.of(id, AnswerStatus.FAILED, null);
        }
        if (q.contains("한도")) {
            return QuestionResult.of(id, AnswerStatus.RATE_LIMITED, null);
        }
        AnswerSource source = new AnswerSource(
                "조선왕릉 소개",
                "국가유산청 궁능유적본부",
                "https://royal.khs.go.kr/ROYAL/contents/R106010000.do",
                "[모의 출처] 실제 근거 설명은 RAG 응답으로 교체됩니다.");
        return new QuestionResult(id, AnswerStatus.ANSWERED,
                "[모의 답변] \"" + q + "\"에 대한 답변이 여기에 표시됩니다. "
                        + "민섭의 RAG API가 연결되면 검수 자료 기반 답변으로 바뀝니다.",
                Collections.singletonList(source), null);
    }
}
