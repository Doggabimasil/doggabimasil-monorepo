package kr.doggabi.server.voice;

import kr.doggabi.server.common.ApiException;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class VoiceServiceTests {

	/** 호출 횟수만 세는 가짜 공급자. */
	private static final class CountingSynthesizer implements SpeechSynthesizer {
		final AtomicInteger calls = new AtomicInteger();

		@Override
		public boolean configured() {
			return true;
		}

		@Override
		public byte[] synthesize(String text, String voiceName, String instructions) {
			calls.incrementAndGet();
			return new byte[]{'R', 'I', 'F', 'F'};
		}
	}

	private static final Instant NOON_KST = Instant.parse("2026-11-04T03:00:00Z");

	@Test
	void dailyLimitResetsAtKstMidnightAndCacheDoesNotCount() {
		CountingSynthesizer synth = new CountingSynthesizer();
		VoiceService service = new VoiceService(synth, Map.of("JEONGNEUNG", "Kore"), Map.of(), 500, 100, 2, 8,
				Clock.fixed(NOON_KST, ZoneOffset.UTC));

		service.speak("u1", "JEONGNEUNG", "하나");
		service.speak("u1", "JEONGNEUNG", "둘");
		assertThat(service.speak("u1", "JEONGNEUNG", "하나").cached()).isTrue(); // 한도 소진 후에도 캐시 재생은 가능
		assertThatThrownBy(() -> service.speak("u1", "JEONGNEUNG", "셋"))
				.isInstanceOfSatisfying(ApiException.class, e -> {
					assertThat(e.code()).isEqualTo("VOICE_DAILY_LIMIT");
					assertThat(e.retryAt()).isEqualTo("2026-11-04T15:00:00Z"); // 다음 날 0시(KST)
				});
		// 다른 사용자는 영향을 받지 않는다.
		service.speak("u2", "JEONGNEUNG", "셋");
		assertThat(synth.calls.get()).isEqualTo(3);
	}

    @Test
    void routesEachSiteToItsConfiguredVoiceAndInstructions() {
        Map<String, String> voices = Map.of("JEONGNEUNG", "coral", "UIREUNG", "cedar", "SIMWOOJANG", "onyx");
        Map<String, String> instructions = Map.of("JEONGNEUNG", "queen", "UIREUNG", "king", "SIMWOOJANG", "poet");
        java.util.List<String> calls = new java.util.ArrayList<>();
        SpeechSynthesizer synth = new SpeechSynthesizer() {
            public boolean configured() { return true; }
            public byte[] synthesize(String text, String voice, String instruction) {
                calls.add(voice + ":" + instruction);
                return new byte[]{'R', 'I', 'F', 'F'};
            }
        };
        VoiceService service = new VoiceService(synth, voices, instructions, 500, 6, 60, 8,
                Clock.fixed(NOON_KST, ZoneOffset.UTC));
        for (String site : java.util.List.of("JEONGNEUNG", "UIREUNG", "SIMWOOJANG")) {
            assertThat(service.speak("user", site, "같은 문장").voiceName()).isEqualTo(voices.get(site));
        }
        assertThat(calls).containsExactly("coral:queen", "cedar:king", "onyx:poet");
        assertThat(service.speak("user", "UIREUNG", "같은 문장").cached()).isTrue();
        assertThat(calls).hasSize(3);
        assertThatThrownBy(() -> service.speak("user", "UNKNOWN", "문장"))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("VOICE_PERSONA_NOT_FOUND"));
    }

	@Test
	void normalizesWhitespace() {
		assertThat(VoiceService.normalize("  정릉은\n  신덕왕후의\t무덤 ")).isEqualTo("정릉은 신덕왕후의 무덤");
		assertThat(VoiceService.normalize(null)).isEmpty();
	}
}
