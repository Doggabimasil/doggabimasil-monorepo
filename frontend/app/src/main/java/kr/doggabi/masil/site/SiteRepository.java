package kr.doggabi.masil.site;

import org.json.JSONException;
import java.io.InterruptedIOException;
import java.time.Instant;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.function.Consumer;

/** Single in-flight request; stale results cannot update either cache or observers after close. */
public final class SiteRepository implements AutoCloseable {
    public interface Source { String load() throws Exception; default void cancel() { } }
    public static final class State {
        public final SiteResponse response;
        public final Instant fetchedAt;
        public final boolean loading, stale, cacheWriteFailed;
        public final String error;
        public final long retryAtMillis;
        State(SiteResponse response, Instant time, boolean loading, boolean stale, String error,
              long retryAtMillis, boolean cacheWriteFailed) {
            this.response = response; this.fetchedAt = time; this.loading = loading;
            this.stale = stale; this.error = error; this.retryAtMillis = retryAtMillis;
            this.cacheWriteFailed = cacheWriteFailed;
        }
    }
    private final Source source;
    private final SiteCache cache;
    private final boolean allowProvisional;
    private final ExecutorService worker;
    private final Executor callback;
    private final Consumer<State> observer;
    private Future<?> task;
    private long generation;
    private boolean closed, inFlight, cacheRead;
    private State state = new State(null, null, false, false, null, 0, false);

    public SiteRepository(Source source, SiteCache cache, boolean allowProvisional,
                          ExecutorService worker, Executor callback, Consumer<State> observer) {
        this.source = source; this.cache = cache; this.allowProvisional = allowProvisional;
        this.worker = worker; this.callback = callback; this.observer = observer;
    }
    public synchronized boolean refresh() {
        if (closed || inFlight || state.retryAtMillis > System.currentTimeMillis()) return false;
        inFlight = true;
        long request = ++generation;
        publish(new State(state.response, state.fetchedAt, true, state.stale, null, 0, state.cacheWriteFailed), request);
        task = worker.submit(() -> fetch(request));
        return true;
    }
    private void fetch(long request) {
        if (!cacheRead) {
            SiteCache.Entry entry = cache.read();
            synchronized (this) {
                if (!current(request)) return;
                cacheRead = true;
                if (entry != null) publish(new State(entry.response, entry.fetchedAt, true, true, null, 0, false), request);
            }
        }
        try {
            SiteResponse response = SiteResponse.parse(source.load(), allowProvisional);
            Instant fetchedAt = Instant.now();
            synchronized (this) {
                if (!current(request)) return;
                boolean writeFailed = false;
                try { cache.write(response, fetchedAt); } catch (Exception e) { writeFailed = true; }
                inFlight = false;
                publish(new State(response, fetchedAt, false, false, null, 0, writeFailed), request);
            }
        } catch (Exception error) {
            synchronized (this) {
                if (!current(request)) return;
                String code = error instanceof SiteApi.Failure ? ((SiteApi.Failure) error).code
                        : error instanceof JSONException ? "INVALID_RESPONSE"
                        : error instanceof InterruptedIOException ? "REQUEST_TIMEOUT" : "NETWORK_ERROR";
                long retryAt = error instanceof SiteApi.Failure ? ((SiteApi.Failure) error).retryAtMillis : 0;
                inFlight = false;
                publish(new State(state.response, state.fetchedAt, false, state.response != null, code, retryAt, state.cacheWriteFailed), request);
            }
        }
    }
    private boolean current(long request) { return !closed && request == generation; }
    private void publish(State next, long request) {
        state = next;
        callback.execute(() -> {
            synchronized (SiteRepository.this) {
                // A later refresh supersedes callbacks queued by an earlier request.
                if (current(request)) observer.accept(next);
            }
        });
    }
    @Override public synchronized void close() {
        closed = true; generation++; source.cancel();
        if (task != null) task.cancel(true);
        worker.shutdownNow();
    }
}
