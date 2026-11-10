package kr.doggabi.masil.chat;
import org.junit.Test;
import static org.junit.Assert.*;

public class ReportTrackerTest {
    @Test public void inFlightSuppressesDuplicateAndSuccessPreventsAnotherReport() {
        ReportTracker tracker = new ReportTracker();
        var attempt = tracker.begin("answer", "wrong_fact");
        assertNull(tracker.begin("answer", "etc"));
        assertTrue(tracker.succeed(attempt));
        assertTrue(tracker.isReported("answer"));
        assertNull(tracker.begin("answer", "wrong_fact"));
        assertFalse(tracker.succeed(attempt));
    }
    @Test public void retryableFailureReusesIdForIdenticalPayload() {
        ReportTracker tracker = new ReportTracker();
        var first = tracker.begin("answer", "wrong_fact");
        assertTrue(tracker.fail(first, true));
        assertSame(first, tracker.begin("answer", "wrong_fact"));
    }
    @Test public void changedReasonAndTerminalFailureGetFreshIds() {
        ReportTracker tracker = new ReportTracker();
        var first = tracker.begin("answer", "wrong_fact");
        tracker.fail(first, true);
        var changed = tracker.begin("answer", "etc");
        assertNotEquals(first.clientReportId, changed.clientReportId);
        tracker.fail(changed, false);
        assertNotEquals(changed.clientReportId, tracker.begin("answer", "etc").clientReportId);
    }
    @Test public void resetRejectsLateCallbacksFromPreviousIdentity() {
        ReportTracker tracker = new ReportTracker();
        var old = tracker.begin("answer", "etc");
        tracker.reset();
        var current = tracker.begin("answer", "etc");
        assertFalse(tracker.succeed(old));
        assertFalse(tracker.fail(old, false));
        assertFalse(tracker.isReported("answer"));
        assertTrue(tracker.succeed(current));
    }
    @Test public void independentAnswersKeepTheirOwnRetries() {
        ReportTracker tracker = new ReportTracker();
        var first = tracker.begin("a", "etc");
        tracker.fail(first, true);
        assertTrue(tracker.succeed(tracker.begin("b", "etc")));
        assertSame(first, tracker.begin("a", "etc"));
    }
}
