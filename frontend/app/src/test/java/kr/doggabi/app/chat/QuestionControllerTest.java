package kr.doggabi.app.chat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

public class QuestionControllerTest {

    /** 직접 실행 시점을 정하는 가짜 스케줄러. */
    private static final class FakeScheduler implements Scheduler {
        final List<Runnable> tasks = new ArrayList<>();

        @Override
        public Task schedule(Runnable runnable, long delayMs) {
            tasks.add(runnable);
            return () -> tasks.remove(runnable);
        }

        void runAll() {
            for (Runnable r : new ArrayList<>(tasks)) {
                tasks.remove(r);
                r.run();
            }
        }
    }

    /** 요청을 모아 두고 테스트에서 응답한다. */
    private static final class FakeApi implements QuestionApi {
        final List<QuestionRequest> requests = new ArrayList<>();
        final List<Callback> callbacks = new ArrayList<>();
        int cancelled;

        @Override
        public Call ask(QuestionRequest request, Callback callback) {
            requests.add(request);
            callbacks.add(callback);
            return () -> cancelled++;
        }

        void respond(int index, AnswerStatus status) {
            callbacks.get(index).onResult(
                    QuestionResult.of(requests.get(index).requestId, status, "text"));
        }
    }

    private final List<QuestionResult> results = new ArrayList<>();
    private final List<Boolean> retryFlags = new ArrayList<>();
    private FakeScheduler scheduler;
    private FakeApi api;
    private QuestionController controller;

    @Before
    public void setUp() {
        scheduler = new FakeScheduler();
        api = new FakeApi();
        controller = new QuestionController(api, scheduler, new QuestionController.Listener() {
            @Override
            public void onSendingChanged(boolean sending) {
            }

            @Override
            public void onResult(QuestionResult result, boolean canRetry) {
                results.add(result);
                retryFlags.add(canRetry);
            }
        }, "JEONGNEUNG", "JEONGNEUNG-01");
    }

    @Test
    public void normalizesWhitespace() {
        assertEquals("정릉은 언제 만들었나요?",
                QuestionController.normalize("  정릉은\n 언제   만들었나요?  "));
    }

    @Test
    public void rejectsEmptyAndTooLong() {
        assertEquals(QuestionController.SubmitResult.EMPTY, controller.submit("   "));
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 501; i++) sb.append('가');
        assertEquals(QuestionController.SubmitResult.TOO_LONG, controller.submit(sb.toString()));
        assertTrue(api.requests.isEmpty());
    }

    @Test
    public void acceptsExactlyMaxLength() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 500; i++) sb.append('가');
        assertEquals(QuestionController.SubmitResult.SENT, controller.submit(sb.toString()));
    }

    @Test
    public void blocksDuplicateSendWhileInFlight() {
        assertEquals(QuestionController.SubmitResult.SENT, controller.submit("질문"));
        assertEquals(QuestionController.SubmitResult.BUSY, controller.submit("질문"));
        assertEquals(1, api.requests.size());
    }

    @Test
    public void deliversAnswerAndAllowsNextQuestion() {
        controller.submit("질문");
        api.respond(0, AnswerStatus.ANSWERED);
        assertEquals(AnswerStatus.ANSWERED, results.get(0).status);
        assertFalse(controller.isSending());
        assertEquals(QuestionController.SubmitResult.SENT, controller.submit("다음 질문"));
    }

    @Test
    public void timeoutFailsAndDropsLateResult() {
        controller.submit("질문");
        scheduler.runAll();
        assertEquals(AnswerStatus.FAILED, results.get(0).status);
        assertEquals(1, api.cancelled);

        api.respond(0, AnswerStatus.ANSWERED);
        assertEquals(1, results.size());
    }

    @Test
    public void retryReusesRequestIdOnlyOnce() {
        controller.submit("질문");
        api.respond(0, AnswerStatus.FAILED);
        assertTrue(retryFlags.get(0));

        assertTrue(controller.retry());
        assertEquals(api.requests.get(0).requestId, api.requests.get(1).requestId);

        api.respond(1, AnswerStatus.FAILED);
        assertFalse(retryFlags.get(1));
        assertFalse(controller.retry());
        assertEquals(2, api.requests.size());
    }

    @Test
    public void newQuestionGetsNewRequestId() {
        controller.submit("질문 1");
        api.respond(0, AnswerStatus.ANSWERED);
        controller.submit("질문 2");
        assertNotEquals(api.requests.get(0).requestId, api.requests.get(1).requestId);
        assertEquals(api.requests.get(0).sessionId, api.requests.get(1).sessionId);
    }

    @Test
    public void cancelledRequestResultIsIgnored() {
        controller.submit("질문");
        controller.cancel();
        api.respond(0, AnswerStatus.ANSWERED);
        assertTrue(results.isEmpty());
        assertFalse(controller.isSending());
    }

    @Test
    public void insufficientEvidenceIsNotRetryable() {
        controller.submit("질문");
        api.respond(0, AnswerStatus.INSUFFICIENT_EVIDENCE);
        assertFalse(retryFlags.get(0));
        assertFalse(controller.retry());
    }
}
