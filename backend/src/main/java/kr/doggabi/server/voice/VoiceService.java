package kr.doggabi.server.voice;

import kr.doggabi.server.common.ApiException;
import kr.doggabi.server.voice.SpeechSynthesizer.SynthesisException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * 정릉(신덕왕후)·의릉(경종)·심우장(한용운)의 인물 목소리 음성 생성.
 * 공급자 비용을 지키기 위해 문장 길이·사용자별 분당/일 한도를 두고, 같은 문장은 메모리 캐시로 다시 쓴다.
 * 캐시 재생은 한도를 쓰지 않는다. 한도·캐시는 프로세스 메모리에만 있고 재시작하면 비워진다.
 */
@Service
public class VoiceService {

	private static final ZoneId KST = ZoneId.of("Asia/Seoul");

	/** 생성한 음성과 응답에 붙일 정보. */
	public record Speech(byte[] wav, String voiceName, boolean cached) {
	}

	private record CacheKey(String siteId, String voiceName, String text) {
	}

	private static final class Usage {
		final Deque<Instant> lastMinute = new ArrayDeque<>();
		LocalDate day;
		int dayCount;
	}

	private final SpeechSynthesizer synthesizer;
	private final Map<String, String> personaVoices;
	private final Map<String, String> personaInstructions;
	private final int maxChars;
	private final int perMinute;
	private final int perDay;
	private final int cacheEntries;
	private final Clock clock;

	private final Map<String, Usage> usage = new HashMap<>();
	private final Map<CacheKey, byte[]> cache;

	@Autowired
	public VoiceService(SpeechSynthesizer synthesizer,
			@Value("${doggabi.voice.personas.jeongneung}") String jeongneungVoice,
			@Value("${doggabi.voice.instructions.jeongneung:}") String jeongneungInstructions,
			@Value("${doggabi.voice.personas.uireung}") String uireungVoice,
			@Value("${doggabi.voice.instructions.uireung:}") String uireungInstructions,
			@Value("${doggabi.voice.personas.simujang}") String simujangVoice,
			@Value("${doggabi.voice.instructions.simujang:}") String simujangInstructions,
			@Value("${doggabi.voice.max-chars}") int maxChars,
			@Value("${doggabi.voice.per-minute}") int perMinute,
			@Value("${doggabi.voice.per-day}") int perDay,
			@Value("${doggabi.voice.cache-entries}") int cacheEntries) {
		this(synthesizer, Map.of("JEONGNEUNG", jeongneungVoice, "UIREUNG", uireungVoice, "SIMWOOJANG", simujangVoice),
				Map.of("JEONGNEUNG", jeongneungInstructions, "UIREUNG", uireungInstructions, "SIMWOOJANG", simujangInstructions),
				maxChars, perMinute, perDay, cacheEntries, Clock.systemUTC());
	}

	VoiceService(SpeechSynthesizer synthesizer, Map<String, String> personaVoices, Map<String, String> personaInstructions,
			int maxChars, int perMinute, int perDay, int cacheEntries, Clock clock) {
		this.synthesizer = synthesizer;
		this.personaVoices = personaVoices;
		this.personaInstructions = personaInstructions;
		this.maxChars = maxChars;
		this.perMinute = perMinute;
		this.perDay = perDay;
		this.cacheEntries = cacheEntries;
		this.clock = clock;
		this.cache = new LinkedHashMap<>(16, 0.75f, true) {
			@Override
			protected boolean removeEldestEntry(Map.Entry<CacheKey, byte[]> eldest) {
				return size() > VoiceService.this.cacheEntries;
			}
		};
	}

	/** 앞뒤 공백을 지우고 연속 공백·줄바꿈을 한 칸으로 줄인다. */
	static String normalize(String raw) {
		return raw == null ? "" : raw.strip().replaceAll("\\s+", " ");
	}

	public Speech speak(String uid, String siteId, String rawText) {
		String voiceName = siteId == null ? null : personaVoices.get(siteId);
		if (voiceName == null || voiceName.isBlank()) {
			throw new ApiException(HttpStatus.NOT_FOUND, "VOICE_PERSONA_NOT_FOUND", "이 장소 인물의 목소리가 아직 준비되지 않았어요.");
		}
		String text = normalize(rawText);
		int length = text.codePointCount(0, text.length());
		if (length == 0 || length > maxChars || text.codePoints().anyMatch(Character::isISOControl)) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "VOICE_TEXT_INVALID",
					"읽을 문장은 1~" + maxChars + "자로 보내 주세요.");
		}
		if (!synthesizer.configured()) {
			throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "VOICE_NOT_CONFIGURED", "음성 서비스가 아직 준비되지 않았어요.");
		}

		CacheKey key = new CacheKey(siteId, voiceName, text);
		synchronized (cache) {
			byte[] hit = cache.get(key);
			if (hit != null) return new Speech(hit, voiceName, true);
		}
		reserve(Objects.requireNonNull(uid));

		byte[] wav;
		try {
			wav = synthesizer.synthesize(text, voiceName, personaInstructions.get(siteId));
		} catch (SynthesisException e) {
			throw switch (e.kind()) {
				case TIMEOUT -> new ApiException(HttpStatus.GATEWAY_TIMEOUT, "VOICE_TIMEOUT",
						"음성을 만드는 데 시간이 오래 걸려요. 글자로 확인해 주세요.", true);
				case BUSY -> new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "VOICE_PROVIDER_BUSY",
						"음성 서비스가 혼잡해요. 잠시 후 다시 시도해 주세요.", true);
				case FAILED -> new ApiException(HttpStatus.BAD_GATEWAY, "VOICE_PROVIDER_FAILED",
						"음성을 만들지 못했어요. 글자로 확인해 주세요.", false);
			};
		}
		synchronized (cache) {
			cache.put(key, wav);
		}
		return new Speech(wav, voiceName, false);
	}

	/** 생성 시도 한 번을 사용자 한도에서 차감한다. 넘으면 다시 시도할 수 있는 시각과 함께 429. */
	private void reserve(String uid) {
		Instant now = clock.instant();
		LocalDate today = LocalDate.ofInstant(now, KST);
		synchronized (usage) {
			Usage u = usage.computeIfAbsent(uid, k -> new Usage());
			if (!today.equals(u.day)) {
				u.day = today;
				u.dayCount = 0;
			}
			while (!u.lastMinute.isEmpty() && !u.lastMinute.peekFirst().isAfter(now.minusSeconds(60))) {
				u.lastMinute.pollFirst();
			}
			if (u.dayCount >= perDay) {
				Instant tomorrow = today.plusDays(1).atStartOfDay(KST).toInstant();
				throw limited("VOICE_DAILY_LIMIT", "오늘 음성 생성 한도를 모두 사용했어요. 글자로 확인해 주세요.", tomorrow);
			}
			if (u.lastMinute.size() >= perMinute) {
				Instant retryAt = u.lastMinute.peekFirst().plusSeconds(60);
				throw limited("VOICE_RATE_LIMIT", "음성 요청이 너무 잦아요. 잠시 후 다시 시도해 주세요.", retryAt);
			}
			u.lastMinute.addLast(now);
			u.dayCount++;
		}
	}

	private static ApiException limited(String code, String message, Instant retryAt) {
		return new ApiException(HttpStatus.TOO_MANY_REQUESTS, code, message, true,
				retryAt.truncatedTo(ChronoUnit.SECONDS).toString());
	}
}
