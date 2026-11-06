package kr.doggabi.server.collection;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;

/** 도감 API 요청·응답 형식. 시각은 모두 UTC ISO-8601 문자열 (예: 2026-11-04T05:12:00Z). */
public final class CollectionDtos {

	private CollectionDtos() {
	}

	/** GET /api/v1/collection — 도깨비불 칸(첫 출시 이야기) 전체와 내 수집 상태. */
	public record ListResponse(int collectedCount, int totalCount, List<Slot> slots) {
	}

	/**
	 * 장소 한 칸. 수집 전이면 collected=false, acquiredAt·summary는 null.
	 *
	 * @param summary 저장한 대화 요약이 있으면 갱신일, 없으면 null (본문은 상세 API에서)
	 */
	public record Slot(String siteId, String siteName, String persona, String storyId, String storyTitle,
			boolean collected, String acquiredAt, SummaryState summary) {
	}

	public record SummaryState(String updatedAt) {
	}

	/** GET /api/v1/collection/{storyId} — 내가 모은 이야기 하나. 요약이 없으면 summary=null. */
	public record DetailResponse(String siteId, String siteName, String persona, String storyId, String storyTitle,
			String acquiredAt, SummaryDetail summary) {
	}

	public record SummaryDetail(String text, String updatedAt, List<SourceView> sources) {
	}

	public record SourceView(String sourceId, String title, String url) {
	}

	/**
	 * POST /api/v1/collection/saves 본문. 사용자가 「도감에 담기」를 눌렀을 때만 보낸다.
	 *
	 * @param saveRequestId 앱이 저장 버튼을 누를 때 만든 UUID. 같은 값으로 재시도하면 같은 결과 (지금은 수집 PK로 보장)
	 * @param mode          STORY_ONLY(기본값) · WITH_SUMMARY(아직 미지원)
	 * @param listening     처음 모을 때 필수. 실제로 들은 음원 구간 (이미 모은 이야기는 없어도 됨)
	 */
	public record SaveRequest(
			@NotBlank @Size(max = 64) String saveRequestId,
			@NotBlank @Size(max = 64) String storyId,
			String mode,
			String summaryPreviewId,
			Boolean replaceConfirmed,
			Listening listening) {
	}

	/**
	 * 청취 기록: 음원 전체 길이와 실제로 재생된 구간 [시작ms, 끝ms] 목록.
	 * 건너뛰기·탐색으로 넘긴 구간은 넣지 않는다. 서버가 합집합으로 고유 청취율을 다시 계산한다.
	 */
	public record Listening(Long durationMs, List<List<Long>> segments) {
	}

	/** result: CREATED(새 수집 → 획득 팝업) · ALREADY_COLLECTED(변경 없음 → 팝업 없음). */
	public record SaveResponse(String result, String storyId, String siteId, String acquiredAt, boolean replayed) {
	}
}
