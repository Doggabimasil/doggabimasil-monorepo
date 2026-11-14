package kr.doggabi.server.member;

import kr.doggabi.server.auth.VerifiedToken;
import java.time.Clock;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 회원 등록·내 정보 조회. 모든 요청은 Authorization: Bearer &lt;Firebase ID 토큰&gt;이 필요하다. */
@RestController
@RequestMapping("/api/v1/members")
public class MemberController {

	private final MemberService memberService;
	private final Clock clock;

	public MemberController(MemberService memberService, Clock clock) {
		this.memberService = memberService;
		this.clock = clock;
	}

	/** 가입 동의 후 회원 등록. 새로 만들면 201, 이미 있으면 200(기존 정보 그대로). */
	@PostMapping
	public ResponseEntity<MemberResponse> register(VerifiedToken token, @RequestBody MemberRegistrationRequest request) {
		MemberService.Registration result = memberService.register(token, request);
		return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK)
				.body(MemberResponse.of(result.member(), token));
	}

	@GetMapping("/me")
	public MemberResponse me(VerifiedToken token) {
		return MemberResponse.of(memberService.me(token), token, clock.instant());
	}
}
