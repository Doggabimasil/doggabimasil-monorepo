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
import java.util.Base64;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 가짜 Gemini 서버로 요청 형식·키 전달·오디오 변환·오류 분류를 확인한다. 실제 공급자는 호출하지 않는다. */
class GeminiSpeechSynthesizerTests {

	private static final String KEY = "AIzaTestOnlyKey0000000000";
	private final JsonMapper mapper = JsonMapper.builder().build();
	private HttpServer server;
	private final AtomicReference<String> seenPath = new AtomicReference<>();
	private final AtomicReference<String> seenKey = new AtomicReference<>();
	private final AtomicReference<String> seenBody = new AtomicReference<>();

	@AfterEach
	void stop() {
		if (server != null) server.stop(0);
	}

	private GeminiSpeechSynthesizer fakeProvider(int status, String body) throws IOException {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/", exchange -> {
			seenPath.set(exchange.getRequestURI().toString());
			seenKey.set(exchange.getRequestHeaders().getFirst("x-goog-api-key"));
			seenBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
			byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
			exchange.sendResponseHeaders(status, bytes.length);
			exchange.getResponseBody().write(bytes);
			exchange.close();
		});
		server.start();
		String endpoint = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1beta";
		return new GeminiSpeechSynthesizer(endpoint, "test-tts", 5, KEY, "", mapper);
	}

	private static String audioResponse(byte[] audio, String mimeType) {
		return "{\"candidates\":[{\"content\":{\"parts\":[{\"inlineData\":{\"mimeType\":\"" + mimeType
				+ "\",\"data\":\"" + Base64.getEncoder().encodeToString(audio) + "\"}}]}}]}";
	}

	@Test
	void sendsTextAndVoiceWithKeyOnlyInHeader() throws IOException {
		byte[] pcm = {1, 0, 2, 0, 3, 0, 4, 0};
		GeminiSpeechSynthesizer synth = fakeProvider(200, audioResponse(pcm, "audio/L16;codec=pcm;rate=24000"));

		byte[] wav = synth.synthesize("정릉은 신덕왕후의 무덤입니다.", "Kore", "ignored instructions");

		assertThat(seenPath.get()).isEqualTo("/v1beta/models/test-tts:generateContent").doesNotContain(KEY);
		assertThat(seenKey.get()).isEqualTo(KEY);
		JsonNode body = mapper.readTree(seenBody.get());
		assertThat(seenBody.get()).doesNotContain("ignored instructions"); // this model would read them aloud
		assertThat(body.at("/contents/0/parts/0/text").asString()).isEqualTo("정릉은 신덕왕후의 무덤입니다.");
		assertThat(body.at("/generationConfig/responseModalities/0").asString()).isEqualTo("AUDIO");
		assertThat(body.at("/generationConfig/speechConfig/voiceConfig/prebuiltVoiceConfig/voiceName").asString())
				.isEqualTo("Kore");
		assertThat(new String(wav, 0, 4, StandardCharsets.US_ASCII)).isEqualTo("RIFF");
		assertThat(wav).hasSize(44 + pcm.length);
	}

	@Test
	void wrapsRawPcmAndKeepsWav() {
		byte[] pcm = new byte[480];
		byte[] wav = GeminiSpeechSynthesizer.toWav(pcm, "audio/L16;codec=pcm;rate=16000");
		ByteBuffer header = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN);
		assertThat(header.getInt(24)).isEqualTo(16_000);     // sample rate
		assertThat(header.getShort(22)).isEqualTo((short) 1); // mono
		assertThat(header.getInt(40)).isEqualTo(pcm.length);  // data size

		byte[] already = {'R', 'I', 'F', 'F', 9, 9};
		assertThat(GeminiSpeechSynthesizer.toWav(already, "audio/wav")).isSameAs(already);
	}

	@Test
	void classifiesProviderErrors() throws IOException {
		assertThatThrownBy(() -> fakeProvider(429, "{}").synthesize("a", "Kore", "ignored instructions"))
				.isInstanceOfSatisfying(SynthesisException.class,
						e -> assertThat(e.kind()).isEqualTo(SynthesisException.Kind.BUSY));
		stop();
		assertThatThrownBy(() -> fakeProvider(400, "{}").synthesize("a", "Kore", "ignored instructions"))
				.isInstanceOfSatisfying(SynthesisException.class,
						e -> assertThat(e.kind()).isEqualTo(SynthesisException.Kind.FAILED));
		stop();
		assertThatThrownBy(() -> fakeProvider(200, "{\"candidates\":[]}").synthesize("a", "Kore", "ignored instructions"))
				.isInstanceOfSatisfying(SynthesisException.class,
						e -> assertThat(e.kind()).isEqualTo(SynthesisException.Kind.FAILED));
	}

	@Test
	void loadsExactlyOneKeySource() throws IOException {
		Path dir = Files.createDirectories(Path.of("build", "test-keys").toAbsolutePath());
		Path file = dir.resolve("key.txt");
		Files.writeString(file, "GEMINI_API_KEY=" + KEY + "\n");

		assertThat(GeminiSpeechSynthesizer.loadKey(KEY, "")).isEqualTo(KEY);
		assertThat(GeminiSpeechSynthesizer.loadKey("", file.toString())).isEqualTo(KEY);
		assertThat(GeminiSpeechSynthesizer.loadKey(KEY, file.toString())).isNull();   // 둘 다 설정
		assertThat(GeminiSpeechSynthesizer.loadKey("", "")).isNull();                 // 미설정
		assertThat(GeminiSpeechSynthesizer.loadKey("", "relative/key.txt")).isNull(); // 상대 경로
	}
}
