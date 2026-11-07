package kr.doggabi.masil.location;

import org.junit.Test;
import static org.junit.Assert.*;
import java.util.concurrent.atomic.AtomicInteger;

public class PendingLocationActionTest {
    @Test public void allowedResultWaitsForForegroundAndRunsOnlyOnce() {
        PendingLocationAction request = new PendingLocationAction();
        AtomicInteger calls = new AtomicInteger();
        request.begin(calls::incrementAndGet);
        request.resume();
        assertEquals(0, calls.get());
        request.result(true);
        assertEquals(0, calls.get());
        request.resume(); request.resume();
        assertEquals(1, calls.get());
    }
    @Test public void deniedAndCancelledRequestsNeverResume() {
        for (boolean denied : new boolean[]{true, false}) {
            PendingLocationAction request = new PendingLocationAction();
            AtomicInteger calls = new AtomicInteger();
            request.begin(calls::incrementAndGet);
            if (denied) request.result(false); else request.cancel();
            request.result(true); request.resume();
            assertEquals(0, calls.get());
        }
    }
    @Test public void leavingAfterGrantBeforeResumeInvalidatesIntent() {
        PendingLocationAction request = new PendingLocationAction();
        AtomicInteger calls = new AtomicInteger();
        request.begin(calls::incrementAndGet);
        request.result(true); request.cancel(); request.resume();
        assertEquals(0, calls.get());
    }
    @Test public void duplicateTapCannotReplaceOriginalIntent() {
        PendingLocationAction request = new PendingLocationAction();
        AtomicInteger calls = new AtomicInteger();
        assertTrue(request.begin(calls::incrementAndGet));
        assertFalse(request.begin(() -> calls.addAndGet(10)));
        request.result(true); request.resume();
        assertEquals(1, calls.get());
    }
}
