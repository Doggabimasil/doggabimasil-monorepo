package kr.doggabi.server.voice;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.net.http.WebSocketHandshakeException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import kr.doggabi.server.voice.SpeechSynthesizer.SynthesisException.Kind;

/**
 * OpenAI Realtime API(gpt-realtime-2.1-mini)로 문장을 읽는다. gpt-4o-mini-tts 계열이 2027-01-06에 종료되며
 * 공식 대체 모델은 /v1/audio/speech를 지원하지 않으므로 요청마다 WebSocket 세션 하나를 열어 낭독시킨다.
 * 말투 지시는 낭독 문장과 분리된 session instructions로 보낸다. 키는 Authorization 헤더로만 보내고 로그에 남기지 않는다.
 * 자동 재시도는 하지 않는다.
 */
@Component
@ConditionalOnProperty(name = "doggabi.voice.provider", havingValue = "openai-realtime", matchIfMissing = true)
public class OpenAiRealtimeSpeechSynthesizer implements SpeechSynthesizer {

	private static final Logger log = LoggerFactory.getLogger(OpenAiRealtimeSpeechSynthesizer.class);

	private final URI uri;
	private final Duration timeout;
	private final String apiKey;
	private final JsonMapper mapper;
	private final HttpClient http;

	public OpenAiRealtimeSpeechSynthesizer(
			@Value("${doggabi.voice.openai.realtime-endpoint}") String endpoint,
			@Value("${doggabi.voice.openai.realtime-model}") String model,
			@Value("${doggabi.voice.timeout-seconds}") int timeoutSeconds,
			@Value("${doggabi.voice.openai.api-key:}") String apiKey,
			@Value("${doggabi.voice.openai.api-key-file:}") String apiKeyFile,
			JsonMapper mapper) {
		this.uri = URI.create(endpoint.replaceAll("/+$", "") + "?model=" + URLEncoder.encode(model, StandardCharsets.UTF_8));
		this.timeout = Duration.ofSeconds(timeoutSeconds);
		this.apiKey = OpenAiSpeechSynthesizer.loadKey(apiKey, apiKeyFile);
		this.mapper = mapper;
		this.http = HttpClient.newBuilder()
				.connectTimeout(Duration.ofSeconds(5))
				.followRedirects(HttpClient.Redirect.NEVER)
				.build();
	}

	@Override
	public boolean configured() {
		return apiKey != null;
	}

	@Override
	public byte[] synthesize(String text, String voiceName, String instructions) {
		if (apiKey == null) throw new SynthesisException(Kind.FAILED, "Voice provider is not configured");
		RealtimeSpeechExchange exchange = new RealtimeSpeechExchange(mapper, text, voiceName, instructions);
		CompletableFuture<byte[]> result = new CompletableFuture<>();
		CompletableFuture<WebSocket> connecting = http.newWebSocketBuilder()
				.header("Authorization", "Bearer " + apiKey)
				.connectTimeout(Duration.ofSeconds(5))
				.buildAsync(uri, new Listener(exchange, result));
		long deadline = System.nanoTime() + timeout.toNanos();
		WebSocket socket = null;
		try {
			socket = connecting.get(timeout.toNanos(), TimeUnit.NANOSECONDS);
			return result.get(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
		} catch (TimeoutException e) {
			throw new SynthesisException(Kind.TIMEOUT, "Voice provider timed out");
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new SynthesisException(Kind.TIMEOUT, "Voice request interrupted");
		} catch (ExecutionException e) {
			throw classify(e.getCause());
		} finally {
			if (socket != null) socket.abort();
			else connecting.cancel(true);
		}
	}

	private static SynthesisException classify(Throwable cause) {
		if (cause instanceof SynthesisException s) return s;
		if (cause instanceof WebSocketHandshakeException h) {
			int status = h.getResponse().statusCode();
			log.warn("Voice provider refused the connection with HTTP {}", status);
			return new SynthesisException(status == 429 || status >= 500 ? Kind.BUSY : Kind.FAILED,
					"Voice provider returned HTTP " + status);
		}
		if (cause instanceof java.net.http.HttpTimeoutException) return new SynthesisException(Kind.TIMEOUT, "Voice provider timed out");
		return new SynthesisException(Kind.BUSY, "Voice provider unreachable");
	}

	/** 텍스트 프레임을 모아 이벤트 단위로 RealtimeSpeechExchange에 넘긴다. */
	private static final class Listener implements WebSocket.Listener {

		private final RealtimeSpeechExchange exchange;
		private final CompletableFuture<byte[]> result;
		private final StringBuilder frame = new StringBuilder();

		Listener(RealtimeSpeechExchange exchange, CompletableFuture<byte[]> result) {
			this.exchange = exchange;
			this.result = result;
		}

		@Override
		public CompletionStage<?> onText(WebSocket socket, CharSequence data, boolean last) {
			frame.append(data);
			if (last && !result.isDone()) {
				String json = frame.toString();
				frame.setLength(0);
				try {
					RealtimeSpeechExchange.Step step = exchange.onEvent(json);
					for (String event : step.outgoing()) socket.sendText(event, true).join();
					if (step.wav() != null) result.complete(step.wav());
				} catch (SynthesisException e) {
					log.warn("Voice synthesis failed: {}", e.getMessage());
					result.completeExceptionally(e);
				} catch (RuntimeException e) {
					result.completeExceptionally(new SynthesisException(Kind.BUSY, "Voice provider connection failed"));
				}
			}
			socket.request(1);
			return null;
		}

		@Override
		public CompletionStage<?> onClose(WebSocket socket, int statusCode, String reason) {
			result.completeExceptionally(new SynthesisException(Kind.BUSY, "Voice provider closed the connection (" + statusCode + ")"));
			return null;
		}

		@Override
		public void onError(WebSocket socket, Throwable error) {
			result.completeExceptionally(new SynthesisException(Kind.BUSY, "Voice provider connection failed"));
		}
	}
}
