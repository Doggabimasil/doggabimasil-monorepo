package kr.doggabi.server.ai;

import org.springframework.core.env.Environment;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

record AiSettings(Duration deadline, Duration sessionIdle, Duration metadataRetention,
                  int minuteLimit, int monthlyLimit, int maxRecentTurns,
                  int maxContextCharacters, byte[] fingerprintKey) {
    static AiSettings from(Environment env) {
        String key = env.getProperty("doggabi.ai.request-hmac-key", "");
        if (!key.isEmpty() && key.length() < 32) throw new IllegalStateException("AI request HMAC key must be at least 32 characters");
        // 회원별 분당 생성 요청과 서비스 전체 월 생성 시도 한도. 재배포 없이 환경 변수로 바꿀 수 있다.
        int minuteLimit = env.getProperty("doggabi.ai.limits.member-per-minute", Integer.class, 3);
        int monthlyLimit = env.getProperty("doggabi.ai.limits.monthly-generations", Integer.class, 1000);
        if (minuteLimit < 1 || monthlyLimit < 1) throw new IllegalStateException("AI limits must be positive");
        return new AiSettings(Duration.ofSeconds(15), Duration.ofMinutes(30), Duration.ofHours(24),
                minuteLimit, monthlyLimit, 3, 1500, key.getBytes(StandardCharsets.UTF_8));
    }
}
