package kr.doggabi.server.voice;

import kr.doggabi.server.auth.AuthErrors;
import kr.doggabi.server.auth.VerifiedToken;
import kr.doggabi.server.member.Member;
import kr.doggabi.server.member.MemberRepository;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 인물 목소리 음성 API. Authorization: Bearer &lt;Firebase ID 토큰&gt;이 필요하다.
 * 기본 해설과 AI 답변을 같은 인물 목소리로 읽는 데 쓴다. 공급자 키는 서버에만 있다.
 */
@RestController
@RequestMapping("/api/v1/voice")
public class VoiceController {

	static final MediaType AUDIO_WAV = MediaType.parseMediaType("audio/wav");

	private final VoiceService voiceService;

	private final MemberRepository members;

	public VoiceController(VoiceService voiceService, MemberRepository members) {
		this.voiceService = voiceService;
		this.members = members;
	}

	/** 문장을 장소 인물(정릉 → 신덕왕후)의 목소리 WAV로 돌려준다. */
	// 오류는 공통 JSON 형식으로 내야 하므로 produces로 audio/wav를 강제하지 않는다.
	@PostMapping("/speech")
	public ResponseEntity<byte[]> speech(VerifiedToken token, @RequestBody SpeechRequest request) {
		String uid = token.uid();
		if (members.hasDeletionRequest(uid) || members.findByUid(uid).filter(Member::isDeletionPending).isPresent()) {
			throw AuthErrors.accountDeleting();
		}
		VoiceService.Speech speech = voiceService.speak(uid, request.siteId(), request.text(), request.language());
		return ResponseEntity.ok()
				.contentType(AUDIO_WAV)
				.cacheControl(CacheControl.noStore())
				.header("X-Voice-Name", speech.voiceName())
				.header("X-Voice-Cache", speech.cached() ? "HIT" : "MISS")
				.header("X-Voice-Synthetic", "true")
				.body(speech.wav());
	}
}
