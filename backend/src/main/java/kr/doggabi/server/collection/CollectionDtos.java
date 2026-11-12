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
			String acquiredAt, SummaryDetail summary, List<SourceView> storySources) {
	}

	public record SummaryDetail(String text, String updatedAt, List<SourceView> sources) {
	}

	public record SourceView(String sourceId, String title, String url) {
	}

	/**
	 * POST /api/v1/collection/saves 본문. 사용자가 「도감에 담기」를 눌렀을 때만 보낸다.
	 *
	 * @param saveRequestId    앱이 저장을 고를 때 만든 UUID. 재시도는 같은 값 · 같은 내용 → 처음 결과(replayed=true)
	 * @param mode             STORY_ONLY(기본값) · WITH_SUMMARY
	 * @param summaryPreviewId WITH_SUMMARY일 때 필수. 서버가 이 ID로 미리보기 본문 · 출처를 가져온다 (앱이 본문을 보내지 않음)
	 * @param replaceConfirmed 이미 저장한 요약을 바꾸는 데 사용자가 동의했으면 true
	 * @param listening        처음 모을 때 필수. 실제로 들은 음원 구간 (이미 모은 이야기는 없어도 됨)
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
	 * 청취 기록: 장소의 전체 이야기 묶음 길이와 실제로 재생된 구간 [시작ms, 끝ms] 목록.
	 * 서로 다른 음원은 등록된 offsetMs를 더한 고정 타임라인으로 보낸다. 건너뛴 구간은 넣지 않는다. 서버가 전체 길이와 합집합 청취율을 다시 검사한다.
	 */
	public record Listening(Long durationMs, List<List<Long>> segments) {
	}

	/**
	 * @param result   CREATED(새 수집 → 획득 팝업) · ALREADY_COLLECTED(이미 모음 → 팝업 없음)
	 * @param summary  NONE(요약 안 바꿈) · SAVED(처음 저장) · REPLACED(기존 요약 교체)
	 * @param replayed 같은 저장 요청의 재전송이라 처음 결과를 그대로 돌려줌. 앱은 이 요청으로 팝업을 이미 띄웠으면 다시 띄우지 않는다
	 */
	public record SaveResponse(String result, String storyId, String siteId, String acquiredAt, String summary,
			boolean replayed) {
	}
}
