package kr.doggabi.server.voice;

import kr.doggabi.server.auth.TokenVerifier;
import kr.doggabi.server.auth.VerifiedToken;
import kr.doggabi.server.voice.SpeechSynthesizer.SynthesisException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class VoiceApiTests {

	private static final byte[] WAV = {'R', 'I', 'F', 'F', 1, 2, 3, 4};

	@DynamicPropertySource
	static void dbPath(DynamicPropertyRegistry registry) throws IOException {
		Path dir = Files.createDirectories(Path.of("build", "test-db").toAbsolutePath());
		registry.add("doggabi.db.path", () -> dir.resolve(UUID.randomUUID() + ".db").toString());
	}

	@MockitoBean
	TokenVerifier tokenVerifier;

	@MockitoBean
	SpeechSynthesizer synthesizer;

	@Autowired
	MockMvc mvc;

	/** 서비스의 한도·캐시는 테스트 사이에 남으므로 테스트마다 다른 사용자·문장을 쓴다. */
	private String uid;

	@BeforeEach
	void setUp() {
		uid = "voice-" + UUID.randomUUID();
		given(tokenVerifier.verify(anyString())).willThrow(new TokenVerifier.InvalidTokenException("bad", null));
		willReturn(new VerifiedToken(uid, null, false, null, null)).given(tokenVerifier).verify("good");
		given(synthesizer.configured()).willReturn(true);
		given(synthesizer.synthesize(anyString(), anyString(), any())).willReturn(WAV);
	}

	private ResultActions speech(String token, String siteId, String text) throws Exception {
		var request = post("/api/v1/voice/speech").contentType(MediaType.APPLICATION_JSON)
				.content("{\"siteId\":" + (siteId == null ? "null" : "\"" + siteId + "\"")
						+ ",\"text\":\"" + text + "\"}");
		if (token != null) request.header("Authorization", "Bearer " + token);
		return mvc.perform(request);
	}

	@Test
	void requiresFirebaseToken() throws Exception {
		speech(null, "JEONGNEUNG", "정릉입니다.").andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("AUTH_REQUIRED"));
		speech("bad", "JEONGNEUNG", "정릉입니다.").andExpect(status().isUnauthorized());
		verify(synthesizer, never()).synthesize(anyString(), anyString(), any());
	}

	@Test
	void returnsJeongneungPersonaWav() throws Exception {
		String text = "정릉은  신덕왕후의\\n무덤입니다. " + uid;
		speech("good", "JEONGNEUNG", text)
				.andExpect(status().isOk())
				.andExpect(content().contentType("audio/wav"))
				.andExpect(header().string("X-Voice-Name", "coral"))
				.andExpect(header().string("X-Voice-Cache", "MISS"))
				.andExpect(header().string("Cache-Control", "no-store"))
				.andExpect(content().bytes(WAV));
		// 공백·줄바꿈을 정리한 문장을 신덕왕후 목소리로 요청한다.
		verify(synthesizer).synthesize(eq("정릉은 신덕왕후의 무덤입니다. " + uid), eq("coral"), contains("왕비"));
	}

	@Test
	void sameTextIsServedFromCache() throws Exception {
		String text = "캐시 확인 " + uid;
		speech("good", "JEONGNEUNG", text).andExpect(header().string("X-Voice-Cache", "MISS"));
		speech("good", "JEONGNEUNG", text).andExpect(status().isOk())
				.andExpect(header().string("X-Voice-Cache", "HIT"));
		verify(synthesizer, times(1)).synthesize(anyString(), anyString(), any());
	}

    @Test
    void returnsUireungAndSimujangPersonaWav() throws Exception {
        speech("good", "UIREUNG", "의릉입니다. " + uid)
                .andExpect(status().isOk()).andExpect(header().string("X-Voice-Name", "cedar"));
        speech("good", "SIMWOOJANG", "심우장입니다. " + uid)
                .andExpect(status().isOk()).andExpect(header().string("X-Voice-Name", "onyx"));
        verify(synthesizer).synthesize(contains("의릉"), eq("cedar"), contains("경종"));
        verify(synthesizer).synthesize(contains("심우장"), eq("onyx"), contains("한용운"));
    }

	@Test
	void rejectsUnknownPersonas() throws Exception {
		speech("good", "UNKNOWN", "의릉입니다.").andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("VOICE_PERSONA_NOT_FOUND"));
		speech("good", null, "정릉입니다.").andExpect(status().isNotFound());
		verify(synthesizer, never()).synthesize(anyString(), anyString(), any());
	}

	@Test
	void rejectsEmptyOrTooLongText() throws Exception {
		speech("good", "JEONGNEUNG", "   ").andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VOICE_TEXT_INVALID"));
		speech("good", "JEONGNEUNG", "가".repeat(501)).andExpect(status().isBadRequest());
		speech("good", "JEONGNEUNG", "가".repeat(500) + uid.substring(0, 0)).andExpect(status().isOk());
	}

	@Test
	void reportsMissingProviderKey() throws Exception {
		given(synthesizer.configured()).willReturn(false);
		speech("good", "JEONGNEUNG", "키 없음 " + uid).andExpect(status().isServiceUnavailable())
				.andExpect(jsonPath("$.code").value("VOICE_NOT_CONFIGURED"))
				.andExpect(jsonPath("$.retryable").value(false));
	}

	@Test
	void limitsGenerationPerMinute() throws Exception {
		for (int i = 0; i < 6; i++) {
			speech("good", "JEONGNEUNG", "한도 " + i + " " + uid).andExpect(status().isOk());
		}
		speech("good", "JEONGNEUNG", "한도 초과 " + uid).andExpect(status().isTooManyRequests())
				.andExpect(jsonPath("$.code").value("VOICE_RATE_LIMIT"))
				.andExpect(jsonPath("$.retryable").value(true))
				.andExpect(jsonPath("$.retryAt").isNotEmpty());
		// 이미 만든 문장의 재생은 한도와 관계없이 캐시에서 준다.
		speech("good", "JEONGNEUNG", "한도 0 " + uid).andExpect(status().isOk())
				.andExpect(header().string("X-Voice-Cache", "HIT"));
	}

	@Test
	void mapsProviderFailures() throws Exception {
		given(synthesizer.synthesize(anyString(), anyString(), any()))
				.willThrow(new SynthesisException(SynthesisException.Kind.TIMEOUT, "t"))
				.willThrow(new SynthesisException(SynthesisException.Kind.BUSY, "b"))
				.willThrow(new SynthesisException(SynthesisException.Kind.FAILED, "f"));
		speech("good", "JEONGNEUNG", "실패 1 " + uid).andExpect(status().isGatewayTimeout())
				.andExpect(jsonPath("$.code").value("VOICE_TIMEOUT")).andExpect(jsonPath("$.retryable").value(true));
		speech("good", "JEONGNEUNG", "실패 2 " + uid).andExpect(status().isServiceUnavailable())
				.andExpect(jsonPath("$.code").value("VOICE_PROVIDER_BUSY"));
		speech("good", "JEONGNEUNG", "실패 3 " + uid).andExpect(status().isBadGateway())
				.andExpect(jsonPath("$.code").value("VOICE_PROVIDER_FAILED")).andExpect(jsonPath("$.retryable").value(false));
	}
}
