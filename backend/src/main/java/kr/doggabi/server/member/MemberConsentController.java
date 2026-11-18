package kr.doggabi.server.member;

import kr.doggabi.server.auth.AuthErrors;
import kr.doggabi.server.auth.CurrentMember;
import kr.doggabi.server.common.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 가입 뒤 선택 동의 변경. 위치기반서비스 이용약관은 가입 때 [선택]이므로,
 * 앱은 AI 현장 질문 직전에 동의를 받아 여기로 보낸다(위치정보법 제18조). 철회도 같은 API로 한다.
 */
@RestController
@RequestMapping("/api/v1/members/me/consents")
class MemberConsentController {

	record LocationConsentRequest(Boolean agreed) {
	}

	record LocationConsentResponse(boolean location) {
	}

	private final MemberRepository members;

	MemberConsentController(MemberRepository members) {
		this.members = members;
	}

	@PutMapping(value = "/location", consumes = "application/json")
	LocationConsentResponse location(@CurrentMember Member member, @RequestBody(required = false) LocationConsentRequest body) {
		if (body == null || body.agreed() == null) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "REQUEST_INVALID", "동의 여부(agreed)를 보내 주세요.");
		}
		if (!members.updateLocationConsent(member.uid(), body.agreed())) {
			throw AuthErrors.accountDeleting();
		}
		return new LocationConsentResponse(body.agreed());
	}
}
