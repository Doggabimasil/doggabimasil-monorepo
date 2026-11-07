package kr.doggabi.masil.site;

import org.junit.Test;
import org.junit.Rule;
import org.junit.rules.TemporaryFolder;
import java.io.IOException;
import java.time.Instant;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.Assert.*;

public class SiteRepositoryTest {
    @Test public void diskWriteFailureKeepsNetworkDataButReportsCacheFailure() throws Exception {
        BlockingQueue<SiteRepository.State> states = new LinkedBlockingQueue<>();
        SiteCache cache = new SiteCache(temp.newFile("not-a-directory"), "write-fail", true);
        try (SiteRepository repo = new SiteRepository(SiteDataTest::fixture, cache, true,
                Executors.newSingleThreadExecutor(), Runnable::run, states::add)) {
            repo.refresh(); SiteRepository.State state = finished(states);
            assertNotNull(state.response); assertNull(state.error);
            assertTrue(state.cacheWriteFailed); assertNull(cache.read());
        }
    }
    @Test public void successfulEmptyResponseIsNotNetworkFailure() throws Exception {
        BlockingQueue<SiteRepository.State> states = new LinkedBlockingQueue<>();
        try (SiteRepository repo = new SiteRepository(
                () -> "{\"schemaVersion\":1,\"contentVersion\":\"empty\",\"items\":[]}",
                new SiteCache(temp.getRoot(), "empty", true), true,
                Executors.newSingleThreadExecutor(), Runnable::run, states::add)) {
            repo.refresh(); SiteRepository.State state = finished(states);
            assertNotNull(state.response); assertTrue(state.response.items.isEmpty());
            assertNull(state.error); assertFalse(state.stale);
        }
    }
    @Rule public TemporaryFolder temp = new TemporaryFolder();
    @Test public void failedRefreshPreservesLastGoodDataAndCache() throws Exception {
        AtomicInteger attempts = new AtomicInteger();
        BlockingQueue<SiteRepository.State> states = new LinkedBlockingQueue<>();
        SiteCache cache = new SiteCache(temp.getRoot(), "debug|test", true);
        try (SiteRepository repo = new SiteRepository(() -> attempts.getAndIncrement() == 0 ? SiteDataTest.fixture() : "invalid", cache, true,
                Executors.newSingleThreadExecutor(), Runnable::run, states::add)) {
            assertTrue(repo.refresh()); SiteRepository.State first = finished(states);
            assertNull(first.error); assertEquals(3, first.response.items.size());
            assertTrue(repo.refresh()); SiteRepository.State failed = finished(states);
            assertEquals("INVALID_RESPONSE", failed.error); assertTrue(failed.stale);
            assertEquals(first.fetchedAt, failed.fetchedAt);
            assertEquals(first.response.json, cache.read().response.json);
        }
    }
    @Test public void readsStaleCacheWhenOfflineButNoCacheIsNotAnEmptySnapshot() throws Exception {
        SiteCache cache = new SiteCache(temp.getRoot(), "offline", true);
        cache.write(SiteResponse.parse(SiteDataTest.fixture(), true), Instant.now());
        BlockingQueue<SiteRepository.State> states = new LinkedBlockingQueue<>();
        try (SiteRepository repo = new SiteRepository(() -> { throw new IOException(); }, cache, true,
                Executors.newSingleThreadExecutor(), Runnable::run, states::add)) {
            repo.refresh(); SiteRepository.State failed = finished(states);
            assertEquals("NETWORK_ERROR", failed.error); assertTrue(failed.stale); assertEquals(3, failed.response.items.size());
        }
        try (SiteRepository repo = new SiteRepository(() -> { throw new IOException(); }, new SiteCache(temp.getRoot(), "missing", true), true,
                Executors.newSingleThreadExecutor(), Runnable::run, states::add)) {
            repo.refresh(); SiteRepository.State failed = finished(states);
            assertNull(failed.response); assertFalse(failed.stale);
        }
    }
    @Test public void singleFlightAndCloseSuppressLateResponseAndCacheWrite() throws Exception {
        CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1), returned = new CountDownLatch(1);
        BlockingQueue<SiteRepository.State> states = new LinkedBlockingQueue<>();
        SiteCache cache = new SiteCache(temp.getRoot(), "late", true);
        SiteRepository repo = new SiteRepository(() -> {
            entered.countDown();
            while (release.getCount() != 0) try { release.await(); } catch (InterruptedException ignored) { }
            try { return SiteDataTest.fixture(); } finally { returned.countDown(); }
        }, cache, true, Executors.newSingleThreadExecutor(), Runnable::run, states::add);
        assertTrue(repo.refresh()); assertTrue(entered.await(2, TimeUnit.SECONDS));
        assertFalse(repo.refresh()); repo.close(); states.clear(); release.countDown();
        assertTrue(returned.await(2, TimeUnit.SECONDS));
        assertNull(states.poll(200, TimeUnit.MILLISECONDS)); assertNull(cache.read()); assertFalse(repo.refresh());
    }
    @Test public void rateLimitPreventsImmediateRetry() throws Exception {
        BlockingQueue<SiteRepository.State> states = new LinkedBlockingQueue<>();
        try (SiteRepository repo = new SiteRepository(() -> { throw new SiteApi.Failure("HTTP_429", System.currentTimeMillis() + 30_000); },
                new SiteCache(temp.getRoot(), "rate", true), true, Executors.newSingleThreadExecutor(), Runnable::run, states::add)) {
            repo.refresh(); assertEquals("HTTP_429", finished(states).error); assertFalse(repo.refresh());
        }
    }
    private SiteRepository.State finished(BlockingQueue<SiteRepository.State> states) throws Exception {
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        while (System.nanoTime() < until) {
            SiteRepository.State state = states.poll(100, TimeUnit.MILLISECONDS);
            if (state != null && !state.loading) return state;
        }
        throw new AssertionError("Request did not finish");
    }
}
