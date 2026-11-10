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

	/** 같은 saveRequestId로 다른 내용을 보냄 → 앱은 새 저장이면 새 ID를 만든다 (재시도는 같은 ID · 같은 내용). */
	static ApiException requestIdReused() {
		return new ApiException(HttpStatus.CONFLICT, "COLL_REQUEST_ID_REUSED",
				"이미 다른 내용으로 처리한 저장 요청이에요.");
	}

	/** 이미 저장한 대화 요약이 있는데 교체 확인 없이 새 요약을 보냄 → 앱은 「바꿀까요?」를 묻는다. 기존 요약은 그대로. */
	static ApiException replaceConfirmRequired() {
		return new ApiException(HttpStatus.CONFLICT, "COLL_REPLACE_CONFIRM_REQUIRED",
				"이미 저장한 대화 요약이 있어요. 새 요약으로 바꿀지 확인해 주세요.");
	}

	/**
	 * 요약 미리보기가 만료 · 신고 · 세션 종료 · 다른 사용자 것이라 저장할 수 없음.
	 * 앱은 미리보기를 버리고 「이야기만 저장」 또는 사용자가 고르는 새 요약 생성을 보여 준다 (자동 재생성 없음).
	 */
	static ApiException previewInvalid() {
		return new ApiException(HttpStatus.GONE, "COLL_PREVIEW_INVALID",
				"이 요약 미리보기는 더 이상 저장할 수 없어요. 이야기만 저장하거나 요약을 새로 만들어 주세요.");
	}

	/** 처음 모으는데 고유 청취율이 80% 미만이거나 청취 기록이 없음 → 앱은 저장 버튼을 잠근다 (T-COLL-02). */
	static ApiException notEligible() {
		return new ApiException(HttpStatus.FORBIDDEN, "COLL_NOT_ELIGIBLE", "이 장소의 전체 이야기를 80% 이상 들으면 도감에 담을 수 있어요.");
	}

	static ApiException requestInvalid() {
		return new ApiException(HttpStatus.BAD_REQUEST, "REQUEST_INVALID", "요청 형식을 확인해 주세요.");
	}
}
