package kr.doggabi.server.voice;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;

import kr.doggabi.server.voice.SpeechSynthesizer.SynthesisException.Kind;

/**
 * OpenAI speech API(gpt-4o-mini-tts)로 문장을 읽는다. 이 모델 계열은 2027-01-06에 종료되므로 VOICE_PROVIDER=openai로 되돌릴 때만 쓴다.
 * 말투 지시는 낭독 문장과 분리된 instructions로 보내므로 소리 내어 읽히지 않는다.
 * 키는 OPENAI_API_KEY 또는 저장소 밖 파일을 가리키는 OPENAI_API_KEY_FILE로만 받으며 로그에 남기지 않는다. 자동 재시도는 하지 않는다.
 */
@Component
@ConditionalOnProperty(name = "doggabi.voice.provider", havingValue = "openai")
public class OpenAiSpeechSynthesizer implements SpeechSynthesizer {

	private static final Logger log = LoggerFactory.getLogger(OpenAiSpeechSynthesizer.class);
	private static final int MAX_RESPONSE_BYTES = 16 * 1024 * 1024;

	private final String endpoint;
	private final String model;
	private final Duration timeout;
	private final String apiKey;
	private final JsonMapper mapper;
	private final HttpClient http;

	public OpenAiSpeechSynthesizer(
			@Value("${doggabi.voice.openai.endpoint}") String endpoint,
			@Value("${doggabi.voice.openai.model}") String model,
			@Value("${doggabi.voice.timeout-seconds}") int timeoutSeconds,
			@Value("${doggabi.voice.openai.api-key:}") String apiKey,
			@Value("${doggabi.voice.openai.api-key-file:}") String apiKeyFile,
			JsonMapper mapper) {
		this.endpoint = endpoint.replaceAll("/+$", "");
		this.model = model;
		this.timeout = Duration.ofSeconds(timeoutSeconds);
		this.apiKey = loadKey(apiKey, apiKeyFile);
		this.mapper = mapper;
		this.http = HttpClient.newBuilder()
				.connectTimeout(Duration.ofSeconds(5))
				.followRedirects(HttpClient.Redirect.NEVER)
				.build();
	}

	/** 두 설정 중 하나만 쓴다. 파일은 절대 경로의 일반 파일이어야 한다. 없거나 잘못되면 미설정(null). */
	static String loadKey(String direct, String file) {
		boolean hasDirect = direct != null && !direct.isBlank();
		boolean hasFile = file != null && !file.isBlank();
		if (hasDirect == hasFile) {
			if (hasDirect) log.warn("Voice disabled: set only one of OPENAI_API_KEY or OPENAI_API_KEY_FILE");
			return null;
		}
		if (hasDirect) return direct.trim();
		Path path = Path.of(file.trim());
		try {
			if (!path.isAbsolute() || !Files.isRegularFile(path)) {
				log.warn("Voice disabled: OPENAI_API_KEY_FILE must be an absolute regular file");
				return null;
			}
			String key = Files.readString(path, StandardCharsets.UTF_8).trim();
			if (key.startsWith("OPENAI_API_KEY=")) key = key.substring("OPENAI_API_KEY=".length());
			return key.isEmpty() ? null : key;
		} catch (IOException e) {
			log.warn("Voice disabled: OPENAI_API_KEY_FILE could not be read");
			return null;
		}
	}

	@Override
	public boolean configured() {
		return apiKey != null;
	}

	@Override
	public byte[] synthesize(String text, String voiceName, String instructions) {
		if (apiKey == null) throw new SynthesisException(Kind.FAILED, "Voice provider is not configured");
		HttpRequest request = HttpRequest.newBuilder(URI.create(endpoint + "/audio/speech"))
				.timeout(timeout)
				.header("Authorization", "Bearer " + apiKey)
				.header("Content-Type", "application/json")
				.POST(HttpRequest.BodyPublishers.ofString(requestBody(text, voiceName, instructions), StandardCharsets.UTF_8))
				.build();
		HttpResponse<byte[]> response;
		try {
			response = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
		} catch (HttpTimeoutException e) {
			throw new SynthesisException(Kind.TIMEOUT, "Voice provider timed out");
		} catch (IOException e) {
			throw new SynthesisException(Kind.BUSY, "Voice provider unreachable");
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new SynthesisException(Kind.TIMEOUT, "Voice request interrupted");
		}
		int status = response.statusCode();
		if (status != 200) {
			log.warn("Voice provider returned HTTP {}", status);
			throw new SynthesisException(status == 429 || status >= 500 ? Kind.BUSY : Kind.FAILED,
					"Voice provider returned HTTP " + status);
		}
		if (response.body().length > MAX_RESPONSE_BYTES) throw new SynthesisException(Kind.FAILED, "Voice response too large");
		return withActualLengths(response.body());
	}

	String requestBody(String text, String voiceName, String instructions) {
		ObjectNode body = mapper.createObjectNode()
				.put("model", model).put("voice", voiceName).put("input", text).put("response_format", "wav");
		if (instructions != null && !instructions.isBlank()) body.put("instructions", instructions);
		return mapper.writeValueAsString(body);
	}

	/** Streamed WAV carries placeholder sizes; rewrite RIFF/data sizes so every player knows the real length. */
	static byte[] withActualLengths(byte[] wav) {
		if (wav.length < 12 || wav[0] != 'R' || wav[1] != 'I' || wav[2] != 'F' || wav[3] != 'F')
			throw new SynthesisException(Kind.FAILED, "Voice response was not WAV");
		int offset = 12;
		while (offset + 8 <= wav.length) {
			String id = new String(wav, offset, 4, StandardCharsets.US_ASCII);
			int size = ByteBuffer.wrap(wav, offset + 4, 4).order(ByteOrder.LITTLE_ENDIAN).getInt();
			if (id.equals("data")) {
				byte[] fixed = Arrays.copyOf(wav, wav.length);
				ByteBuffer buffer = ByteBuffer.wrap(fixed).order(ByteOrder.LITTLE_ENDIAN);
				buffer.putInt(4, wav.length - 8);
				buffer.putInt(offset + 4, wav.length - offset - 8);
				return fixed;
			}
			if (size < 0 || offset + 8L + size > wav.length) break;
			offset += 8 + size + (size & 1);
		}
		throw new SynthesisException(Kind.FAILED, "Voice response had no audio data");
	}
}
