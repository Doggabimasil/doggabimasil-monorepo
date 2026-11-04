package kr.doggabi.server.ai;

import org.springframework.core.env.Environment;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

record AiSettings(Duration deadline, Duration sessionIdle, Duration metadataRetention,
                  int dailyLimit, int minuteLimit, int monthlyLimit, int maxRecentTurns,
                  int maxContextCharacters, byte[] fingerprintKey) {
    static AiSettings from(Environment env) {
        String key = env.getProperty("doggabi.ai.request-hmac-key", "");
        if (!key.isEmpty() && key.length() < 32) throw new IllegalStateException("AI request HMAC key must be at least 32 characters");
        return new AiSettings(Duration.ofSeconds(15), Duration.ofMinutes(30), Duration.ofHours(24),
                20, 3, 1000, 3, 1500, key.getBytes(StandardCharsets.UTF_8));
    }
}
