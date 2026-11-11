package kr.doggabi.server.ai;

import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.*;

class AiProviderGuardTests {
    final JsonMapper mapper = JsonMapper.builder().build();
    final MutableClock clock = new MutableClock(Instant.parse("2026-11-11T03:00:00Z"));

    static final class MutableClock extends Clock {
        Instant now;
        MutableClock(Instant now) { this.now = now; }
        void advance(Duration d) { now = now.plus(d); }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }

    private AiProviderGuard guard(int perMinute, int perDay) {
        return new AiProviderGuard("gemini", new AiProviderGuard.Limits(perMinute, perDay, 3,
                Duration.ofSeconds(30), Duration.ofSeconds(60)), clock);
    }

    private JsonNode calls(Object... callsByProviderAndStatus) throws Exception {
        List<Map<String, Object>> list = new ArrayList<>();
        for (int i = 0; i < callsByProviderAndStatus.length; i += 2) {
            Map<String, Object> call = new HashMap<>();
            call.put("stage", "answer"); call.put("provider", callsByProviderAndStatus[i]);
            Object status = callsByProviderAndStatus[i + 1];
            if (status instanceof Integer code) {
                call.put("httpStatus", code); call.put("outcome", code == 200 ? "response_received" : "api_failed");
            } else { call.put("httpStatus", null); call.put("outcome", status); }
            list.add(call);
        }
        return mapper.readTree(mapper.writeValueAsString(list));
    }

    @Test void globalMinuteAndDailyLimitsRejectWithoutCountingTheRejection() {
        var guard = guard(2, 3);
        for (int i = 0; i < 2; i++) { guard.checkAdmission(); guard.admitted(); }
        assertThatThrownBy(guard::checkAdmission).isInstanceOfSatisfying(AiException.class, e -> {
            assertThat(e.code).isEqualTo("AI_PROVIDER_BUSY");
            assertThat(e.retryAt).isEqualTo("2026-11-11T03:01:00.000Z");
        });
        clock.advance(Duration.ofSeconds(61));
        guard.checkAdmission(); guard.admitted();
        clock.advance(Duration.ofSeconds(61));
        assertThatThrownBy(guard::checkAdmission).isInstanceOfSatisfying(AiException.class,
                e -> assertThat(e.retryAt).isEqualTo("2026-11-11T15:00:00.000Z"));
        clock.advance(Duration.ofHours(12));
        guard.checkAdmission();
    }

    @Test void consecutiveCapacityFailuresOpenThePrimaryCircuitAndOneFailureAfterCooldownReopensIt() throws Exception {
        var guard = guard(10, 100);
        guard.record(calls("gemini", 503, "openai", 200, "gemini", "timeout", "openai", 200));
        assertThat(guard.generationOrder()).isEqualTo("primary-first");
        guard.record(calls("gemini", "transport_failed", "openai", 200));
        assertThat(guard.generationOrder()).isEqualTo("fallback-first");
        clock.advance(Duration.ofSeconds(31));
        assertThat(guard.generationOrder()).isEqualTo("primary-first");
        guard.record(calls("gemini", 503, "openai", 200));
        assertThat(guard.generationOrder()).isEqualTo("fallback-first");
        clock.advance(Duration.ofSeconds(31));
        guard.record(calls("gemini", 200));
        guard.record(calls("gemini", 503));
        assertThat(guard.generationOrder()).isEqualTo("primary-first");
    }

    @Test void rateLimitOpensImmediatelyButAuthOrInvalidOutputDoesNot() throws Exception {
        var guard = guard(10, 100);
        guard.record(calls("gemini", 401, "gemini", "invalid_response", "openai", 503));
        assertThat(guard.generationOrder()).isEqualTo("primary-first");
        guard.record(calls("gemini", 429));
        assertThat(guard.generationOrder()).isEqualTo("fallback-first");
        clock.advance(Duration.ofSeconds(59));
        assertThat(guard.generationOrder()).isEqualTo("fallback-first");
        clock.advance(Duration.ofSeconds(2));
        assertThat(guard.generationOrder()).isEqualTo("primary-first");
    }

    @Test void embeddingAndUnattributedCallsDoNotMoveGeneration() throws Exception {
        var guard = guard(10, 100);
        JsonNode embedding = mapper.readTree("[{\"stage\":\"embedding\",\"provider\":\"gemini\",\"httpStatus\":503,\"outcome\":\"api_failed\"}," +
                "{\"stage\":\"answer\",\"httpStatus\":503,\"outcome\":\"api_failed\"}]");
        for (int i = 0; i < 5; i++) guard.record(embedding);
        assertThat(guard.generationOrder()).isEqualTo("primary-first");
        assertThatThrownBy(() -> new AiProviderGuard("anthropic", new AiProviderGuard.Limits(1, 1, 1,
                Duration.ZERO, Duration.ZERO), clock)).isInstanceOf(IllegalStateException.class);
    }
}
