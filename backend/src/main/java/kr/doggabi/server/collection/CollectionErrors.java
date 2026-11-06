package kr.doggabi.server.collection;

import kr.doggabi.server.common.ApiException;
import org.springframework.http.HttpStatus;

/** 도감 API 오류 (도감 명세 v0.2 4장). 인증 오류는 AuthErrors를 그대로 쓴다. */
final class CollectionErrors {

	private CollectionErrors() {
	}

	/** 내 도감에 없는 이야기. 다른 회원의 수집 여부를 드러내지 않도록 없는 것과 같게 응답한다 (T-COLL-10). */
	static ApiException notFound() {
		return new ApiException(HttpStatus.NOT_FOUND, "COLL_NOT_FOUND", "도감에 없는 이야기예요.");
	}

	/** 저장하려는 이야기가 첫 출시 이야기 목록에 없음 → 앱은 목록을 다시 불러온다. */
	static ApiException storyNotFound() {
		return new ApiException(HttpStatus.NOT_FOUND, "COLL_STORY_NOT_FOUND", "없는 이야기예요.");
	}

	/** 대화 요약 저장(WITH_SUMMARY)은 요약 미리보기 계약(민섭)이 정해진 뒤 연다. */
	static ApiException modeUnsupported() {
		return new ApiException(HttpStatus.BAD_REQUEST, "COLL_MODE_UNSUPPORTED",
				"대화 요약 저장은 아직 준비 중이에요. 이야기만 저장해 주세요.");
	}

	/** 처음 모으는데 고유 청취율이 80% 미만이거나 청취 기록이 없음 → 앱은 저장 버튼을 잠근다 (T-COLL-02). */
	static ApiException notEligible() {
		return new ApiException(HttpStatus.FORBIDDEN, "COLL_NOT_ELIGIBLE", "해설을 80% 이상 들으면 도감에 담을 수 있어요.");
	}

	static ApiException requestInvalid() {
		return new ApiException(HttpStatus.BAD_REQUEST, "REQUEST_INVALID", "요청 형식을 확인해 주세요.");
	}
}
