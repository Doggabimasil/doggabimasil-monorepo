package kr.doggabi.masil.chat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class ReportCallbackTest {

    private static final class FakeScheduler implements Scheduler {
        final Map<Runnable, Long> tasks = new LinkedHashMap<>();

        @Override
        public Task schedule(Runnable runnable, long delayMs) {
            tasks.put(runnable, delayMs);
            return () -> tasks.remove(runnable);
        }

        void runAll() {
            for (Runnable r : new ArrayList<>(tasks.keySet())) r.run();
            tasks.clear();
        }
    }

    @Test
    public void mockReportInvokesOnReported() {
        FakeScheduler scheduler = new FakeScheduler();
        MockQuestionApi api = new MockQuestionApi(scheduler);
        List<String> results = new ArrayList<>();
        api.report("answer-id-1", "wrong_fact", "client-uuid-1", new QuestionApi.ReportCallback() {
            @Override public void onReported() { results.add("ok"); }
            @Override public void onReportFailed(boolean retryable) { results.add("fail"); }
        });
        scheduler.runAll();
        assertEquals(1, results.size());
        assertEquals("ok", results.get(0));
    }

    @Test
    public void mockReportAllReasonsAreAccepted() {
        for (String reason : new String[]{"wrong_fact", "no_source", "inappropriate", "etc"}) {
            FakeScheduler scheduler = new FakeScheduler();
            MockQuestionApi api = new MockQuestionApi(scheduler);
            List<String> results = new ArrayList<>();
            api.report("answer-id", reason, "client-id", new QuestionApi.ReportCallback() {
                @Override public void onReported() { results.add("ok"); }
                @Override public void onReportFailed(boolean retryable) { results.add("fail:" + retryable); }
            });
            scheduler.runAll();
            assertEquals("reason=" + reason, 1, results.size());
            assertEquals("reason=" + reason, "ok", results.get(0));
        }
    }

    @Test
    public void unavailableApiReportFailsWithoutRetry() {
        FakeScheduler scheduler = new FakeScheduler();
        UnavailableQuestionApi api = new UnavailableQuestionApi(scheduler);
        List<String> results = new ArrayList<>();
        api.report("answer-id", "wrong_fact", "client-id", new QuestionApi.ReportCallback() {
            @Override public void onReported() { results.add("ok"); }
            @Override public void onReportFailed(boolean retryable) { results.add("fail:" + retryable); }
        });
        scheduler.runAll();
        assertEquals(1, results.size());
        assertTrue(results.get(0).startsWith("fail:"));
    }
}
