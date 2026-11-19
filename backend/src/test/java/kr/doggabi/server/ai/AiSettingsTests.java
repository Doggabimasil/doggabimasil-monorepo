package kr.doggabi.server.ai;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import static org.assertj.core.api.Assertions.*;

class AiSettingsTests {
    @Test void defaultsKeepThreePerMinuteAndThousandPerMonth() {
        AiSettings settings = AiSettings.from(new MockEnvironment());
        assertThat(settings.minuteLimit()).isEqualTo(3);
        assertThat(settings.monthlyLimit()).isEqualTo(1000);
    }

    @Test void limitsCanBeChangedWithoutRebuilding() {
        AiSettings settings = AiSettings.from(new MockEnvironment()
                .withProperty("doggabi.ai.limits.member-per-minute", "5")
                .withProperty("doggabi.ai.limits.monthly-generations", "3000"));
        assertThat(settings.minuteLimit()).isEqualTo(5);
        assertThat(settings.monthlyLimit()).isEqualTo(3000);
    }

    @Test void nonPositiveLimitsFailStartup() {
        assertThatThrownBy(() -> AiSettings.from(new MockEnvironment()
                .withProperty("doggabi.ai.limits.monthly-generations", "0")))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> AiSettings.from(new MockEnvironment()
                .withProperty("doggabi.ai.limits.member-per-minute", "-1")))
                .isInstanceOf(IllegalStateException.class);
    }
}
