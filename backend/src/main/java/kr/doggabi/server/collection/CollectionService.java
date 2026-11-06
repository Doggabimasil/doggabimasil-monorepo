package kr.doggabi.server.collection;

import kr.doggabi.server.collection.CollectionDtos.DetailResponse;
import kr.doggabi.server.collection.CollectionDtos.ListResponse;
import kr.doggabi.server.collection.CollectionDtos.SaveRequest;
import kr.doggabi.server.collection.CollectionDtos.SaveResponse;
import kr.doggabi.server.collection.CollectionDtos.Slot;
import kr.doggabi.server.collection.CollectionDtos.SourceView;
import kr.doggabi.server.collection.CollectionDtos.SummaryDetail;
import kr.doggabi.server.collection.CollectionDtos.SummaryState;
import kr.doggabi.server.collection.CollectionRepository.Entry;
import kr.doggabi.server.collection.CollectionRepository.SiteStory;
import kr.doggabi.server.member.Member;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/**
 * 도감 조회·저장 (COLL01~03 · 도감 명세 v0.2). 첫 출시 범위:
 * <ul>
 *   <li>이야기만 저장(STORY_ONLY). 대화 요약 저장은 요약 미리보기 계약 확정 후 추가</li>
 *   <li>처음 모을 때는 앱이 보낸 청취 구간으로 고유 청취율을 다시 계산해 80% 이상만 저장한다 (COLL01 · D11).
 *       음원은 앱 안에서 재생되므로 서버가 재생 자체를 볼 수는 없다. 앱이 보낸 구간을 검산하는 수준이다</li>
 *   <li>저장은 사용자가 「도감에 담기」를 고른 경우에만 앱이 요청한다 (자동 저장 없음)</li>
 *   <li>도감 조회에는 위치·현장 확인이 필요 없다 (T-COLL-11)</li>
 * </ul>
 */
@Service
public class CollectionService {

	static final String MODE_STORY_ONLY = "STORY_ONLY";
	static final String MODE_WITH_SUMMARY = "WITH_SUMMARY";
	static final String RESULT_CREATED = "CREATED";
	static final String RESULT_ALREADY_COLLECTED = "ALREADY_COLLECTED";

	private final CollectionRepository repository;

	public CollectionService(CollectionRepository repository) {
		this.repository = repository;
	}

	public ListResponse list(Member member) {
		List<SiteStory> stories = repository.firstReleaseStories();
		Map<String, Entry> mine = repository.entriesOf(member.uid());
		List<Slot> slots = stories.stream().map(s -> {
			Entry e = mine.get(s.storyId());
			SummaryState summary = (e != null && e.summaryUpdatedAt() != null) ? new SummaryState(e.summaryUpdatedAt()) : null;
			return new Slot(s.siteId(), s.siteName(), s.persona(), s.storyId(), s.storyTitle(),
					e != null, e == null ? null : e.acquiredAt(), summary);
		}).toList();
		int collected = (int) slots.stream().filter(Slot::collected).count();
		return new ListResponse(collected, slots.size(), slots);
	}

	public DetailResponse detail(Member member, String storyId) {
		SiteStory story = repository.findFirstReleaseStory(storyId).orElseThrow(CollectionErrors::notFound);
		String acquiredAt = repository.acquiredAt(member.uid(), storyId).orElseThrow(CollectionErrors::notFound);
		SummaryDetail summary = repository.summary(member.uid(), storyId)
				.map(s -> new SummaryDetail(s.text(), s.updatedAt(),
						repository.summarySources(member.uid(), storyId).stream()
								.map(src -> new SourceView(src.sourceId(), src.title(), src.url()))
								.toList()))
				.orElse(null);
		return new DetailResponse(story.siteId(), story.siteName(), story.persona(), story.storyId(), story.storyTitle(),
				acquiredAt, summary);
	}

	/** 저장 결과와 HTTP 상태를 고르기 위한 created 여부를 함께 돌려준다. */
	public record Saved(SaveResponse response, boolean created) {
	}

	public Saved save(Member member, SaveRequest request) {
		String mode = request.mode() == null || request.mode().isBlank() ? MODE_STORY_ONLY : request.mode();
		if (MODE_WITH_SUMMARY.equals(mode)) {
			throw CollectionErrors.modeUnsupported();
		}
		if (!MODE_STORY_ONLY.equals(mode)) {
			throw CollectionErrors.requestInvalid();
		}
		SiteStory story = repository.findFirstReleaseStory(request.storyId()).orElseThrow(CollectionErrors::storyNotFound);
		// 이미 모은 이야기의 재저장은 다시 들을 필요가 없다 (PRD: 기존 수집 항목은 재청취 불필요).
		if (repository.acquiredAt(member.uid(), story.storyId()).isEmpty()) {
			requireEligible(request.listening());
		}
		boolean created = repository.insertIfAbsent(member.uid(), story.storyId());
		String acquiredAt = repository.acquiredAt(member.uid(), story.storyId()).orElseThrow();
		SaveResponse response = new SaveResponse(created ? RESULT_CREATED : RESULT_ALREADY_COLLECTED,
				story.storyId(), story.siteId(), acquiredAt, false);
		return new Saved(response, created);
	}

	/** 고유 청취율 80% 이상만 처음 저장을 허용한다. 청취 기록이 없으면 저장할 수 없다. */
	private static void requireEligible(CollectionDtos.Listening listening) {
		if (listening == null) {
			throw CollectionErrors.notEligible();
		}
		long covered;
		try {
			covered = ListeningCoverage.coveredMs(listening.durationMs(), listening.segments());
		} catch (IllegalArgumentException e) {
			throw CollectionErrors.requestInvalid();
		}
		if (!ListeningCoverage.eligible(covered, listening.durationMs())) {
			throw CollectionErrors.notEligible();
		}
	}
}
