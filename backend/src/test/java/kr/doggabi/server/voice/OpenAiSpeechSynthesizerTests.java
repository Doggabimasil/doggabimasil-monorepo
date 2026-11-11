package kr.doggabi.server.voice;

import com.sun.net.httpserver.HttpServer;
import kr.doggabi.server.voice.SpeechSynthesizer.SynthesisException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 가짜 OpenAI 서버로 요청 형식·키 전달·WAV 길이 보정·오류 분류를 확인한다. 실제 공급자는 호출하지 않는다. */
class OpenAiSpeechSynthesizerTests {

	private static final String KEY = "sk-svcacct-TestOnlyKey000000000000000000";
	private final JsonMapper mapper = JsonMapper.builder().build();
	private HttpServer server;
	private final AtomicReference<String> seenPath = new AtomicReference<>();
	private final AtomicReference<String> seenAuth = new AtomicReference<>();
	private final AtomicReference<String> seenBody = new AtomicReference<>();

	@AfterEach
	void stop() {
		if (server != null) server.stop(0);
	}

	private OpenAiSpeechSynthesizer fakeProvider(int status, byte[] body) throws IOException {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/", exchange -> {
			seenPath.set(exchange.getRequestURI().toString());
			seenAuth.set(exchange.getRequestHeaders().getFirst("Authorization"));
			seenBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
			exchange.sendResponseHeaders(status, body.length);
			exchange.getResponseBody().write(body);
			exchange.close();
		});
		server.start();
		return new OpenAiSpeechSynthesizer("http://127.0.0.1:" + server.getAddress().getPort() + "/v1",
				"test-tts", 5, KEY, "", mapper);
	}

	/** A streamed WAV: RIFF and data sizes are 0xFFFFFFFF placeholders. */
	private static byte[] streamedWav(int pcmBytes) {
		ByteBuffer b = ByteBuffer.allocate(44 + pcmBytes).order(ByteOrder.LITTLE_ENDIAN);
		b.put("RIFF".getBytes(StandardCharsets.US_ASCII)).putInt(-1).put("WAVEfmt ".getBytes(StandardCharsets.US_ASCII))
				.putInt(16).putShort((short) 1).putShort((short) 1).putInt(24000).putInt(48000)
				.putShort((short) 2).putShort((short) 16).put("data".getBytes(StandardCharsets.US_ASCII)).putInt(-1);
		return b.array();
	}

	@Test
	void sendsVoiceAndSeparateInstructionsWithKeyOnlyInHeaderAndFixesWavLengths() throws IOException {
		OpenAiSpeechSynthesizer synth = fakeProvider(200, streamedWav(480));
		byte[] wav = synth.synthesize("정릉은 신덕왕후의 무덤이옵니다.", "coral", "차분하게 말한다.");

		assertThat(seenPath.get()).isEqualTo("/v1/audio/speech");
		assertThat(seenAuth.get()).isEqualTo("Bearer " + KEY);
		JsonNode body = mapper.readTree(seenBody.get());
		assertThat(body.path("voice").asString()).isEqualTo("coral");
		assertThat(body.path("input").asString()).isEqualTo("정릉은 신덕왕후의 무덤이옵니다.");
		assertThat(body.path("instructions").asString()).isEqualTo("차분하게 말한다.");
		assertThat(body.path("response_format").asString()).isEqualTo("wav");
		assertThat(seenBody.get()).doesNotContain(KEY);
		ByteBuffer fixed = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN);
		assertThat(fixed.getInt(4)).isEqualTo(wav.length - 8);
		assertThat(fixed.getInt(40)).isEqualTo(480);
	}

	@Test
	void blankInstructionsAreOmitted() throws IOException {
		fakeProvider(200, streamedWav(2)).synthesize("a", "coral", " ");
		assertThat(mapper.readTree(seenBody.get()).has("instructions")).isFalse();
	}

	@Test
	void providerErrorsAndNonWavAreClassifiedWithoutRetry() throws IOException {
		assertThatThrownBy(() -> fakeProvider(429, new byte[0]).synthesize("a", "coral", null))
				.isInstanceOfSatisfying(SynthesisException.class, e -> assertThat(e.kind()).isEqualTo(SynthesisException.Kind.BUSY));
		stop();
		assertThatThrownBy(() -> fakeProvider(401, new byte[0]).synthesize("a", "coral", null))
				.isInstanceOfSatisfying(SynthesisException.class, e -> assertThat(e.kind()).isEqualTo(SynthesisException.Kind.FAILED));
		stop();
		assertThatThrownBy(() -> fakeProvider(200, "{}".getBytes(StandardCharsets.UTF_8)).synthesize("a", "coral", null))
				.isInstanceOfSatisfying(SynthesisException.class, e -> assertThat(e.kind()).isEqualTo(SynthesisException.Kind.FAILED));
	}

	@Test
	void keyComesFromExactlyOneSourceAndFilePrefixIsStripped() throws IOException {
		Path file = Files.createTempFile("openai", ".env");
		Files.writeString(file, "OPENAI_API_KEY=" + KEY + "\n");
		assertThat(OpenAiSpeechSynthesizer.loadKey("", file.toString())).isEqualTo(KEY);
		assertThat(OpenAiSpeechSynthesizer.loadKey(KEY, "")).isEqualTo(KEY);
		assertThat(OpenAiSpeechSynthesizer.loadKey(KEY, file.toString())).isNull();
		assertThat(OpenAiSpeechSynthesizer.loadKey("", "relative/key.env")).isNull();
		Files.delete(file);
	}
}
