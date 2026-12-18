package kr.doggabi.server.voice;

import kr.doggabi.server.voice.SpeechSynthesizer.SynthesisException;
import kr.doggabi.server.voice.SpeechSynthesizer.SynthesisException.Kind;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Base64;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Realtime 이벤트 흐름(설정 전송·오디오 수집·자막 대조·오류 분류)을 네트워크 없이 확인한다. */
class RealtimeSpeechExchangeTests {

	private final JsonMapper mapper = JsonMapper.builder().build();
	private static final String TEXT = "정릉은 109번이 아니라 119번처럼 외워 두시옵소서.";

	private RealtimeSpeechExchange exchange() {
		return new RealtimeSpeechExchange(mapper, TEXT, "coral", "기품 있는 낮은 목소리");
	}

	private static String audio(byte[] pcm) {
		return "{\"type\":\"response.output_audio.delta\",\"delta\":\"" + Base64.getEncoder().encodeToString(pcm) + "\"}";
	}

	private static String transcript(String delta) {
		return "{\"type\":\"response.output_audio_transcript.delta\",\"delta\":\"" + delta + "\"}";
	}

	private static final String DONE = "{\"type\":\"response.done\",\"response\":{\"status\":\"completed\"}}";

	@Test
	void sessionCreatedSendsReaderSettingsTextAndResponse() {
		List<String> out = exchange().onEvent("{\"type\":\"session.created\"}").outgoing();
		assertThat(out).hasSize(3);
		JsonNode update = mapper.readTree(out.get(0));
		assertThat(update.at("/type").asString()).isEqualTo("session.update");
		assertThat(update.at("/session/audio/output/voice").asString()).isEqualTo("coral");
		assertThat(update.at("/session/audio/output/format/rate").asInt()).isEqualTo(24000);
		assertThat(update.at("/session/reasoning/effort").asString()).isEqualTo("minimal");
		assertThat(update.at("/session/output_modalities/0").asString()).isEqualTo("audio");
		assertThat(update.at("/session/instructions").asString())
				.startsWith(RealtimeSpeechExchange.READER_INSTRUCTIONS).contains("기품 있는 낮은 목소리").doesNotContain(TEXT);
		JsonNode item = mapper.readTree(out.get(1));
		assertThat(item.at("/item/content/0/text").asString()).isEqualTo(TEXT);
		assertThat(mapper.readTree(out.get(2)).at("/type").asString()).isEqualTo("response.create");
	}

	@Test
	void collectsAudioIntoWavWhenTranscriptMatches() {
		RealtimeSpeechExchange ex = exchange();
		ex.onEvent("{\"type\":\"session.created\"}");
		ex.onEvent(audio(new byte[] {1, 2, 3, 4}));
		ex.onEvent(audio(new byte[] {5, 6}));
		ex.onEvent(transcript("정릉은 1 0 9번이 아니라 "));
		ex.onEvent(transcript("119번처럼 외워 두시옵소서"));
		byte[] wav = ex.onEvent(DONE).wav();
		ByteBuffer b = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN);
		assertThat(new String(wav, 0, 4)).isEqualTo("RIFF");
		assertThat(b.getInt(4)).isEqualTo(wav.length - 8);
		assertThat(b.getInt(24)).isEqualTo(24000);
		assertThat(b.getInt(40)).isEqualTo(6);
		assertThat(wav).hasSize(50);
	}

	@Test
	void rejectsAudioWhoseTranscriptChangedTheText() {
		RealtimeSpeechExchange ex = exchange();
		ex.onEvent(audio(new byte[] {1, 2}));
		ex.onEvent(transcript("정릉은 유정동에 있었사옵니다."));
		assertThatThrownBy(() -> ex.onEvent(DONE)).isInstanceOf(SynthesisException.class)
				.extracting(e -> ((SynthesisException) e).kind()).isEqualTo(Kind.FAILED);
	}

	@Test
	void rejectsIncompleteOrSilentResponses() {
		RealtimeSpeechExchange ex = exchange();
		ex.onEvent(transcript(TEXT));
		assertThatThrownBy(() -> ex.onEvent(DONE)).isInstanceOf(SynthesisException.class).hasMessageContaining("no audio");
		RealtimeSpeechExchange cut = exchange();
		cut.onEvent(audio(new byte[] {1, 2}));
		assertThatThrownBy(() -> cut.onEvent("{\"type\":\"response.done\",\"response\":{\"status\":\"incomplete\"}}"))
				.isInstanceOf(SynthesisException.class).hasMessageContaining("incomplete");
	}

	@Test
	void classifiesProviderErrors() {
		assertThatThrownBy(() -> exchange().onEvent("{\"type\":\"error\",\"error\":{\"type\":\"invalid_request_error\",\"code\":\"rate_limit_exceeded\"}}"))
				.extracting(e -> ((SynthesisException) e).kind()).isEqualTo(Kind.BUSY);
		assertThatThrownBy(() -> exchange().onEvent("{\"type\":\"error\",\"error\":{\"type\":\"invalid_request_error\",\"code\":\"invalid_value\"}}"))
				.extracting(e -> ((SynthesisException) e).kind()).isEqualTo(Kind.FAILED);
	}

	@Test
	void comparisonIgnoresOnlySpacingPunctuationAndCase() {
		assertThat(RealtimeSpeechExchange.sameWords("Call 119, now.", "call 1 1 9 now")).isTrue();
		assertThat(RealtimeSpeechExchange.sameWords("义陵建于1724年。", "义陵建于1724年")).isTrue();
		assertThat(RealtimeSpeechExchange.sameWords("도성 안 정동", "도성 안 유정동")).isFalse();
	}
}
