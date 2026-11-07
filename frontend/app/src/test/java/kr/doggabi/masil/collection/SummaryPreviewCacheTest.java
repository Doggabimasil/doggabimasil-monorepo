package kr.doggabi.masil.collection;

import org.junit.Test;
import java.time.Instant;
import java.util.Collections;
import static org.junit.Assert.*;

public class SummaryPreviewCacheTest {
    private SummaryContext context(String uid, String session) {
        return new SummaryContext(uid, "context", session, "JEONGNEUNG", "JEONGNEUNG-01");
    }
    private CollectionModels.SummaryPreview preview(String id) {
        return new CollectionModels.SummaryPreview(id, "JEONGNEUNG-01", "검수 근거 문장", Collections.emptyList(), "2026-11-07T01:30:00.000Z");
    }
    @Test public void togglingOrReopeningKeepsSameGenerationRequestAndCompletedPreview() {
        SummaryPreviewCache cache = new SummaryPreviewCache();
        SummaryContext scope = context("member", "session");
        SummaryPreviewCache.Entry first = cache.acquire(scope);
        assertTrue(cache.complete(first, preview("preview"))); // May arrive after UI unchecked/closed.
        SummaryPreviewCache.Entry again = cache.acquire(context("member", "session"));
        assertSame(first, again); assertEquals(first.requestId, again.requestId);
        assertEquals("preview", again.preview.previewId);
    }
    @Test public void onlyExplicitRegenerateCreatesAnotherRequestInSameScope() {
        SummaryPreviewCache cache = new SummaryPreviewCache();
        SummaryContext scope = context("member", "session");
        SummaryPreviewCache.Entry first = cache.acquire(scope);
        assertEquals(first.requestId, cache.acquire(scope).requestId); // Includes a retry after response loss.
        SummaryPreviewCache.Entry newer = cache.regenerate(scope);
        assertNotEquals(first.requestId, newer.requestId);
        assertFalse(cache.complete(first, preview("old")));
        assertNull(newer.preview);
    }
    @Test public void accountSessionAndExplicitEndNeverInheritOrAcceptLatePreview() {
        SummaryPreviewCache cache = new SummaryPreviewCache();
        SummaryPreviewCache.Entry first = cache.acquire(context("alice", "one"));
        assertNotSame(first, cache.acquire(context("bob", "one")));
        assertFalse(cache.complete(first, preview("alice")));
        SummaryPreviewCache.Entry second = cache.acquire(context("bob", "two"));
        cache.clear(); assertFalse(cache.complete(second, preview("late")));
    }
    @Test public void expiredReportedOrConsumedPreviewCannotBeReused() {
        SummaryPreviewCache cache = new SummaryPreviewCache();
        SummaryPreviewCache.Entry entry = cache.acquire(context("member", "session"));
        cache.complete(entry, preview("preview"));
        assertFalse(entry.expired(Instant.parse("2026-11-07T01:29:59.999Z")));
        assertTrue(entry.expired(Instant.parse("2026-11-07T01:30:00Z")));
        cache.invalidate(entry); // A GET returning 410 after report/session invalidation.
        assertNull(entry.preview); assertTrue(entry.invalid);
        assertFalse(cache.complete(entry, preview("late")));
        SummaryPreviewCache.Entry fresh = cache.regenerate(entry.context);
        cache.complete(fresh, preview("saved")); cache.consumed("saved");
        assertTrue(fresh.invalid); assertNull(fresh.preview);
    }
}
