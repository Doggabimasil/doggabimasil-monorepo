package kr.doggabi.masil.chat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class QuestionControllerTest {

    /** 지연 시간별로 모아 두고 테스트에서 실행 시점을 정하는 가짜 스케줄러. */
    private static final class FakeScheduler implements Scheduler {
        final Map<Runnable, Long> tasks = new LinkedHashMap<>();

        @Override
        public Task schedule(Runnable runnable, long delayMs) {
            tasks.put(runnable, delayMs);
            return () -> tasks.remove(runnable);
        }

        void run(long delayMs) {
            for (Map.Entry<Runnable, Long> e : new ArrayList<>(tasks.entrySet())) {
                if (e.getValue() != delayMs || !tasks.containsKey(e.getKey())) continue;
                tasks.remove(e.getKey());
                e.getKey().run();
            }
        }
    }

    /** 요청을 모아 두고 테스트에서 응답한다. */
    private static final class FakeApi implements QuestionApi {
        final List<QuestionRequest> requests = new ArrayList<>();
        final List<Callback> callbacks = new ArrayList<>();
        final List<QuestionResult> receipts = new ArrayList<>();
        final List<String> closedSessions = new ArrayList<>();
        String serverRequestId;
        int stopped;
        int cancelled;
        boolean respondDuringStop;

        @Override
        public Call ask(QuestionRequest request, Callback callback) {
            requests.add(request);
            callbacks.add(callback);
            String id = serverRequestId;
            return new Call() {
                @Override
                public void stop() {
                    stopped++;
                    if (respondDuringStop) callback.onResult(QuestionResult.of(request.clientRequestId, AnswerStatus.ANSWERED, "late"));
                }

                @Override
                public void cancel() {
                    cancelled++;
                    if (respondDuringStop) callback.onResult(QuestionResult.of(request.clientRequestId, AnswerStatus.ANSWERED, "late"));
                }

                @Override
                public String requestId() {
                    return id;
                }
            };
        }

        @Override
        public void acknowledge(QuestionResult result) {
            receipts.add(result);
        }

        @Override
        public void closeSession(String sessionId) {
            closedSessions.add(sessionId);
        }

        @Override
        public void report(String answerId, String reason, String clientReportId, ReportCallback callback) {
        }

        void respond(int index, AnswerStatus status) {
            callbacks.get(index).onResult(
                    QuestionResult.of(requests.get(index).clientRequestId, status, "text"));
        }

        void respond(int index, QuestionResult result) {
            callbacks.get(index).onResult(result);
        }
    }

    private final List<QuestionResult> results = new ArrayList<>();
    private final List<Boolean> retryFlags = new ArrayList<>();
    private int slowNotices;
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
            public void onSlow() {
                slowNotices++;
            }

            @Override
            public void onResult(QuestionResult result, boolean canRetry) {
                results.add(result);
                retryFlags.add(canRetry);
            }
        }, "JEONGNEUNG", "integration-jeongneung-01");
    }

    private QuestionResult delivered(int index, AnswerStatus status) {
        QuestionRequest r = api.requests.get(index);
        return new QuestionResult(r.clientRequestId, "server-" + index, status, "text", null,
                "delivery-" + index, status.hasAnswer(), null, false);
    }

    /** 질문마다 그 순간의 앱 언어로 보내고, 재시도는 처음 보낸 질문의 언어를 그대로 쓴다. */
    @Test
    public void sendsTheCurrentAnswerLanguageAndKeepsItOnRetry() {
        String[] language = {"en"};
        QuestionController localized = new QuestionController(api, scheduler, new QuestionController.Listener() {
            @Override public void onSendingChanged(boolean sending) { }
            @Override public void onSlow() { }
            @Override public void onResult(QuestionResult result, boolean canRetry) { retryFlags.add(canRetry); }
        }, "JEONGNEUNG", "integration-jeongneung-01", () -> language[0]);

        api.serverRequestId = "server-original";
        localized.submit("Who are you?");
        assertEquals("en", api.requests.get(0).language);
        language[0] = "zh-CN"; // 실패한 뒤 앱 언어를 바꿔도 재시도는 같은 질문이다.
        scheduler.run(QuestionController.TIMEOUT_MS);
        assertTrue(localized.retry());
        assertEquals("server-original", api.requests.get(1).retryOfRequestId);
        assertEquals("en", api.requests.get(1).language);
        api.respond(1, AnswerStatus.ANSWERED);

        localized.submit("你是谁？");
        assertEquals("zh-CN", api.requests.get(2).language);
        controller.submit("질문");
        assertEquals(null, api.requests.get(3).language);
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
    public void showsSlowNoticeAfterSixSeconds() {
        controller.submit("질문");
        scheduler.run(QuestionController.SLOW_NOTICE_MS);
        assertEquals(1, slowNotices);
        assertTrue(controller.isSending());
    }

    @Test
    public void timeoutStopsWithoutServerCancelAndDropsLateResult() {
        controller.submit("질문");
        scheduler.run(QuestionController.TIMEOUT_MS);
        assertEquals(AnswerStatus.TIMED_OUT, results.get(0).status);
        assertEquals(1, api.stopped);
        assertEquals(0, api.cancelled);

        api.respond(0, delivered(0, AnswerStatus.ANSWERED));
        assertEquals(1, results.size());
        assertTrue(api.receipts.isEmpty());
    }

    @Test
    public void timeoutKeepsServerRequestIdForRetry() {
        api.serverRequestId = "server-original";
        controller.submit("질문");
        scheduler.run(QuestionController.TIMEOUT_MS);
        assertTrue(retryFlags.get(0));

        assertTrue(controller.retry());
        QuestionRequest retry = api.requests.get(1);
        assertNotEquals(api.requests.get(0).clientRequestId, retry.clientRequestId);
        assertEquals("server-original", retry.retryOfRequestId);
        assertEquals(api.requests.get(0).question, retry.question);
        assertEquals(api.requests.get(0).contextId, retry.contextId);
    }

    @Test
    public void retryWithoutServerOperationResendsSameClientRequestIdOnce() {
        controller.submit("질문");
        api.respond(0, AnswerStatus.FAILED);
        assertTrue(retryFlags.get(0));

        assertTrue(controller.retry());
        assertEquals(api.requests.get(0).clientRequestId, api.requests.get(1).clientRequestId);
        assertNull(api.requests.get(1).retryOfRequestId);

        api.respond(1, AnswerStatus.FAILED);
        assertFalse(retryFlags.get(1));
        assertFalse(controller.retry());
        assertEquals(2, api.requests.size());
    }

    @Test
    public void serverMarkedNonRetryableFailureCannotRetry() {
        controller.submit("질문");
        QuestionRequest r = api.requests.get(0);
        api.respond(0, new QuestionResult(r.clientRequestId, "server-0", AnswerStatus.FAILED,
                null, null, null, false, "AI_SOURCE_VALIDATION_FAILED", false));
        assertFalse(retryFlags.get(0));
        assertFalse(controller.retry());
    }

    @Test
    public void newQuestionGetsNewRequestIdInSameSessionAndContext() {
        controller.submit("질문 1");
        api.respond(0, AnswerStatus.ANSWERED);
        controller.submit("질문 2");
        assertNotEquals(api.requests.get(0).clientRequestId, api.requests.get(1).clientRequestId);
        assertEquals(api.requests.get(0).sessionId, api.requests.get(1).sessionId);
        assertEquals(api.requests.get(0).contextId, api.requests.get(1).contextId);
    }

    @Test
    public void userCancelNotifiesServerAndIgnoresLateResult() {
        controller.submit("질문");
        controller.cancel();
        assertEquals(1, api.cancelled);
        assertEquals(AnswerStatus.CANCELLED, results.get(0).status);
        api.respond(0, AnswerStatus.ANSWERED);
        assertEquals(1, results.size());
        assertFalse(controller.isSending());
    }

    @Test
    public void receiptIsSentOncePerDeliveredResult() {
        controller.submit("질문");
        QuestionResult result = delivered(0, AnswerStatus.ANSWERED);
        api.respond(0, result);
        controller.acknowledge(result);
        controller.acknowledge(result);
        assertEquals(1, api.receipts.size());
        assertEquals("delivery-0", api.receipts.get(0).deliveryId);
    }

    @Test
    public void insufficientEvidenceIsAcknowledgedButNotRetryable() {
        controller.submit("질문");
        QuestionResult result = delivered(0, AnswerStatus.INSUFFICIENT_EVIDENCE);
        api.respond(0, result);
        controller.acknowledge(result);
        assertEquals(1, api.receipts.size());
        assertFalse(retryFlags.get(0));
        assertFalse(controller.retry());
    }

    @Test
    public void closeDropsInFlightResultAndClosesSession() {
        controller.submit("질문");
        String session = api.requests.get(0).sessionId;
        controller.close();
        api.respond(0, delivered(0, AnswerStatus.ANSWERED));
        assertTrue(results.isEmpty());
        assertEquals(1, api.stopped);
        assertEquals(session, api.closedSessions.get(0));
        assertEquals(QuestionController.SubmitResult.CLOSED, controller.submit("새 질문"));
    }

    @Test public void unicodeSpacesMatchServerNormalization() {
        assertEquals("정릉 질문", QuestionController.normalize("\u3000정릉\u00a0\u2007질문\u202f"));
        assertEquals(QuestionController.SubmitResult.EMPTY, controller.submit("\u00a0\u3000"));
        assertEquals(0, api.requests.size());
    }
    @Test public void closeRejectsSynchronousTransportCallback() {
        api.respondDuringStop = true;
        controller.submit("old place");
        controller.close();
        assertTrue(results.isEmpty());
        assertTrue(api.receipts.isEmpty());
    }
    @Test public void cancelRejectsSynchronousTransportCallback() {
        api.respondDuringStop = true;
        controller.submit("old place"); controller.cancel();
        assertEquals(1, results.size());
        assertEquals(AnswerStatus.CANCELLED, results.get(0).status);
    }
    @Test public void timeoutRejectsSynchronousTransportCallback() {
        api.respondDuringStop = true;
        controller.submit("old place"); scheduler.run(QuestionController.TIMEOUT_MS);
        assertEquals(1, results.size());
        assertEquals(AnswerStatus.TIMED_OUT, results.get(0).status);
    }
    @Test public void limitCountsUnicodeCodePointsInsteadOfUtf16Units() {
        assertEquals(QuestionController.SubmitResult.SENT, controller.submit("😀".repeat(500)));
        controller.cancel();
        assertEquals(QuestionController.SubmitResult.TOO_LONG, controller.submit("😀".repeat(501)));
        assertEquals(1, api.requests.size());
    }
    @Test public void rejectsControlCharacterBeforeApiCall() {
        assertEquals(QuestionController.SubmitResult.INVALID, controller.submit("정릉\u0000질문"));
        assertEquals(0, api.requests.size());
    }
}
