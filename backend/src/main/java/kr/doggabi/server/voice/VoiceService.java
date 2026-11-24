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

	private record CacheKey(String siteId, String voiceName, String language, String text) {
	}

	/** 한국어 지시문은 설정값 그대로 쓰고, 영어·중국어 지시문은 여기에 둔다(로컬 다국어 시험용). */
	private static final Map<String, String> FOREIGN_INSTRUCTIONS = Map.of(
			"JEONGNEUNG/en", "A synthetic voice portraying Queen Sindeok, consort of King Taejo, the founder of Joseon. A woman of about forty with a dignified, calm, low voice, speaking slowly in English as if seated with one guest who has come to Jeongneung. Enunciate clearly and take a breath between sentences. Do not exaggerate emotion; let only a slight tremor in when she speaks of her children. No shouting or sobbing, no high girlish tone, no laughter, background sound or added lines; read only the given English sentences. Read the numbers 109 and 119 digit by digit, clearly and slowly.",
			"JEONGNEUNG/zh-CN", "扮演朝鲜开国君主太祖的王妃神德王后的合成声音。四十岁上下的女性，声音端庄、沉静、偏低，像与一位来到贞陵的客人对坐交谈那样，用普通话慢慢地说。吐字清晰，句与句之间换一口气。情感不夸张，只在说到子女时略带一丝颤动。不要呵斥或哭腔，不要年轻女孩般的高音，不要笑声、背景音或额外台词，只朗读给定的中文句子。数字109和119要逐位读出，清楚而缓慢。",
			"UIREUNG/en", "A synthetic voice portraying King Gyeongjong, the twentieth king of Joseon. A man in his mid-thirties with a low, soft voice; a quiet and gentle man speaking slowly in English to one guest at his side. Speak plainly and pause briefly between sentences. No commanding tone of majesty, no old man's voice, no groan of grievance or frailty; give weight only when he speaks of his mother. No laughter, background sound or added lines; read only the given English sentences. Read the numbers 109 and 119 digit by digit, clearly and slowly.",
			"UIREUNG/zh-CN", "扮演朝鲜第二十代国王景宗的合成声音。三十五岁左右的男性，声音低而柔和，像一位寡言温和的人在客人身旁轻声说话那样，用普通话慢慢地说。吐字清楚，句与句之间稍作停顿。不要摆出君王威严的号令，不要老人的声音，不要流露委屈或病弱的呻吟，只在说到母亲时加重语气。不要笑声、背景音或额外台词，只朗读给定的中文句子。数字109和119要逐位读出，清楚而缓慢。",
			"SIMWOOJANG/en", "A synthetic voice portraying Manhae Han Yong-un. A man of about sixty with a firm, clear, mid-low voice, speaking in English as if sharing his thoughts with a guest in a small study, upright and distinct. Put firm strength into words about independence and resolve, and soften warmly when encouraging the young. No sermon or oratory, no period-drama tone, no overly old or hoarse voice; breathe naturally and pause briefly after important words. No singing, background sound or added lines; read only the given English sentences. Read the numbers 109 and 119 digit by digit, clearly and slowly.",
			"SIMWOOJANG/zh-CN", "扮演万海韩龙云的合成声音。六十岁上下的男性，声音坚实、清朗、中低音，像在小书房里向客人讲述自己的想法那样，用普通话端正、分明地说。说到独立与志向时坚定有力，勉励年轻人时温和下来。不要说教或演讲腔，不要古装剧腔，不要过于苍老或沙哑的声音；呼吸自然，重要的话之后稍作停顿。不要歌唱、背景音或额外台词，只朗读给定的中文句子。数字109和119要逐位读出，清楚而缓慢。");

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
		return speak(uid, siteId, rawText, null);
	}

	/** language가 없으면 한국어(지금과 같다). 지원하지 않는 값은 400. */
	public Speech speak(String uid, String siteId, String rawText, String requestedLanguage) {
		String language = requestedLanguage == null ? "ko" : requestedLanguage;
		if (!java.util.Set.of("ko", "en", "zh-CN").contains(language)) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "VOICE_TEXT_INVALID", "지원하지 않는 언어예요.");
		}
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

		CacheKey key = new CacheKey(siteId, voiceName, language, text);
		synchronized (cache) {
			byte[] hit = cache.get(key);
			if (hit != null) return new Speech(hit, voiceName, true);
		}
		reserve(Objects.requireNonNull(uid));

		byte[] wav;
		try {
			wav = synthesizer.synthesize(text, voiceName, "ko".equals(language)
					? personaInstructions.get(siteId) : FOREIGN_INSTRUCTIONS.get(siteId + "/" + language));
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
