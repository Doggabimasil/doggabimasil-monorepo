package kr.doggabi.server.ai;

import java.time.*;
import java.util.*;
import tools.jackson.databind.JsonNode;

/**
 * Server-wide generation protection for one JVM: a global question admission limit and a circuit breaker
 * per provider. While the primary provider's circuit is open the worker is told to try the fallback first.
 */
final class AiProviderGuard {
    static final Set<Integer> CAPACITY_STATUSES = Set.of(429, 500, 502, 503, 504);
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    record Limits(int questionsPerMinute, int questionsPerDay, int failureThreshold,
                  Duration openFor, Duration rateLimitedFor) {}

    private static final class Circuit {
        int consecutiveFailures;
        Instant openUntil;
    }

    private final String primary;
    private final Limits limits;
    private final Clock clock;
    private final Deque<Instant> lastMinute = new ArrayDeque<>();
    private final Map<String, Circuit> circuits = new HashMap<>();
    private LocalDate day;
    private int dayCount;

    AiProviderGuard(String primary, Limits limits, Clock clock) {
        if (!Set.of("gemini", "openai").contains(primary)) throw new IllegalStateException("Unknown generation provider");
        if (limits.questionsPerMinute() < 1 || limits.questionsPerDay() < 1 || limits.failureThreshold() < 1)
            throw new IllegalStateException("AI provider limits must be positive");
        this.primary = primary; this.limits = limits; this.clock = clock;
    }

    /** Rejects before any charge or worker start; nothing is consumed. */
    synchronized void checkAdmission() {
        Instant now = clock.instant();
        prune(now);
        if (dayCount >= limits.questionsPerDay())
            throw new AiException(429, "AI_PROVIDER_BUSY",
                    AiTypes.time(now.atZone(KST).toLocalDate().plusDays(1).atStartOfDay(KST).toInstant()));
        if (lastMinute.size() >= limits.questionsPerMinute())
            throw new AiException(429, "AI_PROVIDER_BUSY", AiTypes.time(lastMinute.peekFirst().plusSeconds(60)));
    }

    /** Counts an accepted question (call only after the request row was committed). */
    synchronized void admitted() {
        Instant now = clock.instant();
        prune(now);
        lastMinute.addLast(now);
        dayCount++;
    }

    synchronized String generationOrder() {
        Circuit circuit = circuits.get(primary);
        return circuit != null && circuit.openUntil != null && clock.instant().isBefore(circuit.openUntil)
                ? "fallback-first" : "primary-first";
    }

    /** Learns from the worker's sanitized generation call trace. Embedding has its own lexical fallback. */
    synchronized void record(JsonNode providerCalls) {
        if (providerCalls == null || !providerCalls.isArray()) return;
        Instant now = clock.instant();
        for (JsonNode call : providerCalls) {
            String provider = call.path("provider").asString("");
            if (provider.isEmpty() || "embedding".equals(call.path("stage").asString())) continue;
            Circuit circuit = circuits.computeIfAbsent(provider, k -> new Circuit());
            String outcome = call.path("outcome").asString();
            int status = call.path("httpStatus").asInt(0);
            if ("response_received".equals(outcome)) {
                circuit.consecutiveFailures = 0;
                circuit.openUntil = null;
            } else if (status == 429) {
                circuit.consecutiveFailures++;
                circuit.openUntil = now.plus(limits.rateLimitedFor());
            } else if (CAPACITY_STATUSES.contains(status) || "timeout".equals(outcome) || "transport_failed".equals(outcome)) {
                // The count is kept while open, so one failure after the cooldown reopens the circuit.
                if (++circuit.consecutiveFailures >= limits.failureThreshold()) circuit.openUntil = now.plus(limits.openFor());
            }
        }
    }

    private void prune(Instant now) {
        while (!lastMinute.isEmpty() && !lastMinute.peekFirst().isAfter(now.minusSeconds(60))) lastMinute.removeFirst();
        LocalDate today = now.atZone(KST).toLocalDate();
        if (!today.equals(day)) { day = today; dayCount = 0; }
    }
}
