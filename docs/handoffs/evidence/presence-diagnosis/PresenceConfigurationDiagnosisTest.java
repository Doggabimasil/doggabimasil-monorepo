package kr.doggabi.server.ai;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import tools.jackson.databind.json.JsonMapper;
import java.time.Instant;
import java.nio.file.Path;
import static org.assertj.core.api.Assertions.*;

class PresenceConfigurationDiagnosisTest {
    private final Instant now = Instant.parse("2026-11-16T00:00:00Z");
    private AiTypes.Presence point(double lat, double lng) {
        return new AiTypes.Presence(lat, lng, 10, now);
    }
    @Test void approvedPolicyAcceptsRealJeongneungAndRejectsSyntheticLocation() throws Exception {
        var file=Path.of(System.getProperty("presence.review.file"));
        var policy=new AiPresencePolicy(JsonMapper.builder().build().readTree(file.toFile()));
        policy.verify("JEONGNEUNG", point(37.602178717850805,127.0056565434175),now);
        assertThatThrownBy(()->policy.verify("JEONGNEUNG",point(37.0,127.0),now))
            .isInstanceOfSatisfying(AiException.class,e->assertThat(e.code).isEqualTo("AI_NOT_ON_SITE"));
        assertThatThrownBy(()->policy.verify("JEONGNEUNG",null,now))
            .isInstanceOfSatisfying(AiException.class,e->assertThat(e.code).isEqualTo("AI_PRESENCE_UNVERIFIED"));
    }
    @Test void demoIgnoresApprovedFileAndRejectsRealJeongneung() throws Exception {
        var env=new MockEnvironment().withProperty("doggabi.ai.demo.enabled","true")
            .withProperty("doggabi.ai.demo.token","synthetic-diagnosis-token-only")
            .withProperty("server.address","127.0.0.1")
            .withProperty("doggabi.ai.presence.config",System.getProperty("presence.review.file"));
        env.setActiveProfiles("local","ai-demo");
        var policy=new AiConfiguration().aiPresencePolicy(env,JsonMapper.builder().build());
        policy.verify("JEONGNEUNG",point(37.0,127.0),now);
        assertThatThrownBy(()->policy.verify("JEONGNEUNG",point(37.602178717850805,127.0056565434175),now))
            .isInstanceOfSatisfying(AiException.class,e->assertThat(e.code).isEqualTo("AI_NOT_ON_SITE"));
    }
}
