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
 *   <li>청취 자격(80%)은 앱 판정을 따른다. 서버 재확인은 원섭 청취 기록 계약 후 추가 (명세 9장)</li>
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
			throw CollectionErrors.modeInvalid();
		}
		SiteStory story = repository.findFirstReleaseStory(request.storyId()).orElseThrow(CollectionErrors::storyNotFound);
		boolean created = repository.insertIfAbsent(member.uid(), story.storyId());
		String acquiredAt = repository.acquiredAt(member.uid(), story.storyId()).orElseThrow();
		SaveResponse response = new SaveResponse(created ? RESULT_CREATED : RESULT_ALREADY_COLLECTED,
				story.storyId(), story.siteId(), acquiredAt, false);
		return new Saved(response, created);
	}
}
