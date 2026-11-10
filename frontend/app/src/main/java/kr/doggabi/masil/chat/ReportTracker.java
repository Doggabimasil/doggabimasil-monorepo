package kr.doggabi.masil.chat;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Main-thread report lifecycle; retries keep an ID only for the same immutable payload. */
public final class ReportTracker {
    public static final class Attempt {
        public final String clientReportId = UUID.randomUUID().toString();
        private final String answerId;
        private final String reason;
        private boolean inFlight;
        private Attempt(String answerId, String reason) {
            this.answerId = answerId;
            this.reason = reason;
        }
    }
    private final Map<String, Attempt> pending = new HashMap<>();
    private final Set<String> reported = new HashSet<>();
    public Attempt begin(String answerId, String reason) {
        if (answerId == null || reported.contains(answerId)) return null;
        Attempt attempt = pending.get(answerId);
        if (attempt != null && attempt.inFlight) return null;
        if (attempt == null || !java.util.Objects.equals(attempt.reason, reason)) {
            attempt = new Attempt(answerId, reason);
            pending.put(answerId, attempt);
        }
        attempt.inFlight = true;
        return attempt;
    }
    public boolean succeed(Attempt attempt) {
        if (!isActive(attempt)) return false;
        pending.remove(attempt.answerId);
        reported.add(attempt.answerId);
        return true;
    }
    public boolean fail(Attempt attempt, boolean retryable) {
        if (!isActive(attempt)) return false;
        attempt.inFlight = false;
        if (!retryable) pending.remove(attempt.answerId);
        return true;
    }
    private boolean isActive(Attempt attempt) {
        return attempt != null && attempt.inFlight && pending.get(attempt.answerId) == attempt;
    }
    public boolean isReported(String answerId) { return reported.contains(answerId); }
    public void reset() { pending.clear(); reported.clear(); }
}
