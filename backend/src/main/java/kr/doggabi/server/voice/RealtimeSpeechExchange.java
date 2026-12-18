package kr.doggabi.server.voice;

import kr.doggabi.server.voice.SpeechSynthesizer.SynthesisException;
import kr.doggabi.server.voice.SpeechSynthesizer.SynthesisException.Kind;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.ByteArrayOutputStream;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Realtime API 이벤트로 문장 하나를 낭독시키는 한 번의 주고받기(네트워크 없음).
 * session.created를 받으면 낭독 설정·문장·응답 요청을 보내고, 오디오 조각을 모은 뒤 response.done에서 끝낸다.
 * 대화 모델이므로 모델이 문장을 바꿔 읽지 않았는지 오디오 자막을 원문과 비교해, 다르면 실패로 돌려 기기 TTS·글자 대체 흐름을 따른다.
 */
final class RealtimeSpeechExchange {

	static final int SAMPLE_RATE = 24000;
	private static final int MAX_PCM_BYTES = 16 * 1024 * 1024;
	private static final Pattern IGNORED_IN_COMPARISON = Pattern.compile("[\\s\\p{P}]");

	static final String READER_INSTRUCTIONS = "You are a text-to-speech reader. Read the user's text aloud exactly as written, "
			+ "word for word, in the language it is written in. Do not add, omit, reorder, translate, answer, or comment on anything. "
			+ "Speak only the given text, then stop.";

	private final JsonMapper mapper;
	private final String text;
	private final String voiceName;
	private final String instructions;
	private final ByteArrayOutputStream pcm = new ByteArrayOutputStream();
	private final StringBuilder transcript = new StringBuilder();
	private boolean started;

	RealtimeSpeechExchange(JsonMapper mapper, String text, String voiceName, String instructions) {
		this.mapper = mapper;
		this.text = text;
		this.voiceName = voiceName;
		this.instructions = instructions;
	}

	/** 보낼 이벤트 목록(JSON 문자열). 서버 이벤트를 받을 때마다 호출하고, 결과가 null이 아니면 낭독이 끝난 것이다. */
	Step onEvent(String json) {
		JsonNode event;
		try {
			event = mapper.readTree(json);
		} catch (RuntimeException e) {
			throw new SynthesisException(Kind.FAILED, "Voice provider sent an unreadable event");
		}
		String type = event.path("type").asString("");
		switch (type) {
			case "session.created" -> {
				if (started) return Step.CONTINUE;
				started = true;
				return new Step(List.of(sessionUpdate(), userText(), responseCreate()), null);
			}
			case "response.output_audio.delta" -> {
				byte[] chunk;
				try {
					chunk = Base64.getDecoder().decode(event.path("delta").asString(""));
				} catch (IllegalArgumentException e) {
					throw new SynthesisException(Kind.FAILED, "Voice provider sent invalid audio");
				}
				if (pcm.size() + chunk.length > MAX_PCM_BYTES) throw new SynthesisException(Kind.FAILED, "Voice response too large");
				pcm.writeBytes(chunk);
				return Step.CONTINUE;
			}
			case "response.output_audio_transcript.delta" -> {
				transcript.append(event.path("delta").asString(""));
				return Step.CONTINUE;
			}
			case "response.done" -> {
				return new Step(List.of(), finish(event.path("response")));
			}
			case "error" -> throw providerError(event.path("error"));
			default -> {
				return Step.CONTINUE;
			}
		}
	}

	private byte[] finish(JsonNode response) {
		String status = response.path("status").asString("");
		if (!"completed".equals(status)) {
			String reason = response.path("status_details").path("error").path("code").asString("");
			throw new SynthesisException("rate_limit_exceeded".equals(reason) ? Kind.BUSY : Kind.FAILED,
					"Voice response ended as " + (status.isEmpty() ? "unknown" : status));
		}
		if (pcm.size() == 0) throw new SynthesisException(Kind.FAILED, "Voice response had no audio data");
		if (!sameWords(text, transcript.toString()))
			throw new SynthesisException(Kind.FAILED, "Voice response did not match the requested text");
		return wav(pcm.toByteArray());
	}

	/** 공백·문장부호·대소문자만 무시하고 같은 글자를 읽었는지 본다(숫자를 한 자씩 띄어 읽은 자막도 같다고 본다). */
	static boolean sameWords(String expected, String spoken) {
		return comparable(expected).equals(comparable(spoken));
	}

	private static String comparable(String value) {
		return IGNORED_IN_COMPARISON.matcher(value).replaceAll("").toLowerCase(Locale.ROOT);
	}

	private static SynthesisException providerError(JsonNode error) {
		String code = error.path("code").asString("");
		String type = error.path("type").asString("");
		boolean busy = "rate_limit_exceeded".equals(code) || "server_error".equals(type);
		return new SynthesisException(busy ? Kind.BUSY : Kind.FAILED,
				"Voice provider error " + (code.isEmpty() ? type : code));
	}

	private String sessionUpdate() {
		ObjectNode session = mapper.createObjectNode().put("type", "realtime");
		session.putArray("output_modalities").add("audio");
		session.putObject("reasoning").put("effort", "minimal");
		ObjectNode output = session.putObject("audio").putObject("output").put("voice", voiceName);
		output.putObject("format").put("type", "audio/pcm").put("rate", SAMPLE_RATE);
		String direction = instructions == null || instructions.isBlank() ? READER_INSTRUCTIONS
				: READER_INSTRUCTIONS + "\n\nVoice and delivery direction (do not read this aloud):\n" + instructions;
		session.put("instructions", direction);
		ObjectNode event = mapper.createObjectNode().put("type", "session.update");
		event.set("session", session);
		return mapper.writeValueAsString(event);
	}

	private String userText() {
		ObjectNode item = mapper.createObjectNode().put("type", "message").put("role", "user");
		ArrayNode content = item.putArray("content");
		content.addObject().put("type", "input_text").put("text", text);
		ObjectNode event = mapper.createObjectNode().put("type", "conversation.item.create");
		event.set("item", item);
		return mapper.writeValueAsString(event);
	}

	private String responseCreate() {
		return mapper.writeValueAsString(mapper.createObjectNode().put("type", "response.create"));
	}

	/** 16-bit mono PCM에 WAV 머리를 붙인다. */
	static byte[] wav(byte[] pcm) {
		java.nio.ByteBuffer b = java.nio.ByteBuffer.allocate(44 + pcm.length).order(java.nio.ByteOrder.LITTLE_ENDIAN);
		b.put(new byte[] {'R', 'I', 'F', 'F'}).putInt(36 + pcm.length).put(new byte[] {'W', 'A', 'V', 'E', 'f', 'm', 't', ' '})
				.putInt(16).putShort((short) 1).putShort((short) 1).putInt(SAMPLE_RATE).putInt(SAMPLE_RATE * 2)
				.putShort((short) 2).putShort((short) 16).put(new byte[] {'d', 'a', 't', 'a'}).putInt(pcm.length).put(pcm);
		return b.array();
	}

	/** 보낼 이벤트와, 끝났으면 WAV. */
	record Step(List<String> outgoing, byte[] wav) {
		static final Step CONTINUE = new Step(List.of(), null);
	}
}
