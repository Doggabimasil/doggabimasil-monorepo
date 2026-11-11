package kr.doggabi.server.voice;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.io.ByteArrayOutputStream;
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
import java.util.Base64;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import kr.doggabi.server.voice.SpeechSynthesizer.SynthesisException.Kind;

/**
 * Gemini TTS(generateContent, AUDIO 응답)로 문장을 읽는다.
 * 키는 GEMINI_API_KEY 또는 저장소 밖 파일을 가리키는 GEMINI_API_KEY_FILE로만 받으며 URL·로그에 남기지 않는다.
 * 현재 TTS 모델은 문장 앞의 말투 지시까지 소리 내어 읽으므로, 검수된 문장만 보내고 인물 목소리는 목소리 이름으로 고정한다.
 * 자동 재시도는 하지 않는다.
 */
@Component
@ConditionalOnProperty(name = "doggabi.voice.provider", havingValue = "gemini")
public class GeminiSpeechSynthesizer implements SpeechSynthesizer {

	private static final Logger log = LoggerFactory.getLogger(GeminiSpeechSynthesizer.class);
	private static final Pattern RATE = Pattern.compile("rate=(\\d+)");
	private static final int DEFAULT_PCM_RATE = 24_000;
	private static final int MAX_RESPONSE_BYTES = 16 * 1024 * 1024;

	private final String endpoint;
	private final String model;
	private final Duration timeout;
	private final String apiKey;
	private final JsonMapper mapper;
	private final HttpClient http;

	public GeminiSpeechSynthesizer(
			@Value("${doggabi.voice.endpoint}") String endpoint,
			@Value("${doggabi.voice.model}") String model,
			@Value("${doggabi.voice.timeout-seconds}") int timeoutSeconds,
			@Value("${doggabi.voice.api-key:}") String apiKey,
			@Value("${doggabi.voice.api-key-file:}") String apiKeyFile,
			JsonMapper mapper) {
		this.endpoint = endpoint.replaceAll("/+$", "");
		this.model = model;
		this.timeout = Duration.ofSeconds(timeoutSeconds);
		this.apiKey = loadKey(apiKey, apiKeyFile);
		this.mapper = mapper;
		this.http = HttpClient.newBuilder()
				.connectTimeout(Duration.ofSeconds(5))
				.followRedirects(HttpClient.Redirect.NEVER) // 키 헤더가 다른 주소로 가지 않게 한다.
				.build();
	}

	/** 두 설정 중 하나만 쓴다. 파일은 절대 경로의 일반 파일이어야 한다. 없거나 잘못되면 미설정(null). */
	static String loadKey(String direct, String file) {
		boolean hasDirect = direct != null && !direct.isBlank();
		boolean hasFile = file != null && !file.isBlank();
		if (hasDirect == hasFile) {
			if (hasDirect) log.warn("Voice disabled: set only one of GEMINI_API_KEY or GEMINI_API_KEY_FILE");
			return null;
		}
		if (hasDirect) return direct.trim();
		Path path = Path.of(file.trim());
		try {
			if (!path.isAbsolute() || !Files.isRegularFile(path)) {
				log.warn("Voice disabled: GEMINI_API_KEY_FILE must be an absolute regular file");
				return null;
			}
			String key = Files.readString(path, StandardCharsets.UTF_8).trim();
			if (key.startsWith("GEMINI_API_KEY=")) key = key.substring("GEMINI_API_KEY=".length());
			return key.isEmpty() ? null : key;
		} catch (IOException e) {
			log.warn("Voice disabled: GEMINI_API_KEY_FILE could not be read");
			return null;
		}
	}

	@Override
	public boolean configured() {
		return apiKey != null;
	}

	@Override
	public byte[] synthesize(String text, String voiceName, String instructions) {
		// This TTS model reads style instructions aloud, so only the reviewed sentence is sent.
		if (apiKey == null) throw new SynthesisException(Kind.FAILED, "Voice provider is not configured");
		HttpRequest request = HttpRequest.newBuilder(URI.create(endpoint + "/models/" + model + ":generateContent"))
				.timeout(timeout)
				.header("x-goog-api-key", apiKey)
				.header("Content-Type", "application/json")
				.POST(HttpRequest.BodyPublishers.ofString(requestBody(text, voiceName), StandardCharsets.UTF_8))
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
			// 응답 본문에는 요청 문장이 섞일 수 있으므로 상태 코드만 남긴다.
			log.warn("Voice provider returned HTTP {}", status);
			throw new SynthesisException(status == 429 || status >= 500 ? Kind.BUSY : Kind.FAILED,
					"Voice provider returned HTTP " + status);
		}
		if (response.body().length > MAX_RESPONSE_BYTES) {
			throw new SynthesisException(Kind.FAILED, "Voice response too large");
		}
		return parseAudio(mapper.readTree(response.body()));
	}

	String requestBody(String text, String voiceName) {
		ObjectNode body = mapper.createObjectNode();
		body.putArray("contents").addObject().putArray("parts").addObject().put("text", text);
		ObjectNode config = body.putObject("generationConfig");
		config.putArray("responseModalities").add("AUDIO");
		config.putObject("speechConfig").putObject("voiceConfig")
				.putObject("prebuiltVoiceConfig").put("voiceName", voiceName);
		return mapper.writeValueAsString(body);
	}

	/** 첫 오디오 조각을 WAV로 돌려준다. 원시 PCM(L16)이면 WAV 헤더를 붙인다. */
	static byte[] parseAudio(JsonNode response) {
		for (JsonNode part : response.path("candidates").path(0).path("content").path("parts")) {
			JsonNode inline = part.path("inlineData");
			if (!inline.has("data")) continue;
			byte[] audio = Base64.getDecoder().decode(inline.path("data").asString());
			if (audio.length == 0) break;
			return toWav(audio, inline.path("mimeType").asString(""));
		}
		throw new SynthesisException(Kind.FAILED, "Voice response had no audio");
	}

	static byte[] toWav(byte[] audio, String mimeType) {
		if (audio.length >= 4 && audio[0] == 'R' && audio[1] == 'I' && audio[2] == 'F' && audio[3] == 'F') {
			return audio;
		}
		Matcher m = RATE.matcher(mimeType);
		int rate = m.find() ? Integer.parseInt(m.group(1)) : DEFAULT_PCM_RATE;
		ByteBuffer header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
		header.put("RIFF".getBytes(StandardCharsets.US_ASCII)).putInt(36 + audio.length)
				.put("WAVEfmt ".getBytes(StandardCharsets.US_ASCII)).putInt(16)
				.putShort((short) 1).putShort((short) 1)            // PCM, mono
				.putInt(rate).putInt(rate * 2)
				.putShort((short) 2).putShort((short) 16)           // 16-bit
				.put("data".getBytes(StandardCharsets.US_ASCII)).putInt(audio.length);
		ByteArrayOutputStream out = new ByteArrayOutputStream(44 + audio.length);
		out.writeBytes(header.array());
		out.writeBytes(audio);
		return out.toByteArray();
	}
}
