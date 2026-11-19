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
import kr.doggabi.server.ai.AiSummaryBridge;
import kr.doggabi.server.ai.AiTypes;
import kr.doggabi.server.member.Member;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 도감 조회·저장 (COLL01~03 · 도감 명세 v0.2). 첫 출시 범위:
 * <ul>
 *   <li>이야기만 저장(STORY_ONLY · 기본값)과 대화 요약도 저장(WITH_SUMMARY · AI_SUMMARY_REPORT_API.md의 서버 미리보기)</li>
 *   <li>같은 저장 요청의 재전송은 처음 결과를 그대로 돌려준다 (collection_save_requests)</li>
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
	static final String SUMMARY_NONE = "NONE";
	static final String SUMMARY_SAVED = "SAVED";
	static final String SUMMARY_REPLACED = "REPLACED";

	private final CollectionRepository repository;
	private final AiSummaryBridge bridge;
	private final TransactionTemplate tx;
	private final JsonMapper mapper;
	private final CollectionListeningPolicy listeningPolicy;
	private final CollectionStorySources storySources;
	private final Object saveLock = new Object();

	public CollectionService(CollectionRepository repository, AiSummaryBridge bridge,
			PlatformTransactionManager transactionManager, JsonMapper mapper, CollectionListeningPolicy listeningPolicy,
			CollectionStorySources storySources) {
		this.repository = repository;
		this.bridge = bridge;
		this.tx = new TransactionTemplate(transactionManager);
		this.mapper = mapper;
		this.listeningPolicy = listeningPolicy;
		this.storySources = storySources;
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
				acquiredAt, summary, storySources.forStory(story.storyId()));
	}

	/** 저장 결과와 HTTP 상태를 고르기 위한 created 여부를 함께 돌려준다. */
	public record Saved(SaveResponse response, boolean created) {
	}

	/**
	 * 「도감에 담기」 저장 (COLL01 · COLL02 · CHAT04).
	 * <ol>
	 *   <li>같은 UID · saveRequestId · 같은 내용의 재전송이면 처음 결과를 replayed=true로 돌려준다. 다른 내용이면 409</li>
	 *   <li>처음 모으는 이야기면 고유 청취율 80%를 검산한다</li>
	 *   <li>WITH_SUMMARY는 {@link AiSummaryBridge#commit}이 미리보기(본인 · 이야기 · 세션 · 만료 · 신고 · 콘텐츠 버전)를 검증하고
	 *       연 트랜잭션 안에서 도감 · 요약 · 저장 기록을 함께 쓴다. 쓰기가 실패하면 롤백되고 미리보기는 소비되지 않는다</li>
	 *   <li>이미 저장한 요약은 replaceConfirmed=true일 때만 바꾼다. 아니면 409로 기존 요약을 그대로 둔다</li>
	 * </ol>
	 * 브리지가 트랜잭션을 직접 열기 때문에 이 메서드에는 {@code @Transactional}을 붙이지 않는다.
	 * 단일 서버 JVM · SQLite 구성(AiStoreLock과 같은 전제)에서 저장 요청을 하나씩 처리한다.
	 */
	public Saved save(Member member, SaveRequest request) {
		String mode = request.mode() == null || request.mode().isBlank() ? MODE_STORY_ONLY : request.mode();
		if (!MODE_STORY_ONLY.equals(mode) && !MODE_WITH_SUMMARY.equals(mode)) {
			throw CollectionErrors.requestInvalid();
		}
		boolean withSummary = MODE_WITH_SUMMARY.equals(mode);
		String previewId = request.summaryPreviewId() == null || request.summaryPreviewId().isBlank()
				? null : request.summaryPreviewId();
		// 요약 저장에는 미리보기 ID가 꼭 있어야 하고, 이야기만 저장에는 없어야 한다 (어느 쪽인지 헷갈리지 않게)
		if (withSummary != (previewId != null) || (previewId != null && previewId.length() > 64)) {
			throw CollectionErrors.requestInvalid();
		}
		SiteStory story = repository.findFirstReleaseStory(request.storyId()).orElseThrow(CollectionErrors::storyNotFound);
		String uid = member.uid();
		String saveRequestId = request.saveRequestId();
		String hash = requestHash(story.storyId(), mode, previewId, Boolean.TRUE.equals(request.replaceConfirmed()),
				request.listening());

		synchronized (saveLock) {
			if (!withSummary) {
				return tx.execute(status -> replay(uid, saveRequestId, hash)
						.orElseGet(() -> write(uid, saveRequestId, request, story, mode, hash, null)));
			}
			try {
				return bridge.commit(uid, story.storyId(), previewId,
						() -> replay(uid, saveRequestId, hash),
						preview -> write(uid, saveRequestId, request, story, mode, hash, preview));
			} catch (AiSummaryBridge.InvalidPreview e) {
				throw CollectionErrors.previewInvalid();
			}
		}
	}

	/** 이미 커밋된 같은 저장이면 그 결과. 같은 ID에 다른 내용이면 409. 기록이 없으면 새 저장. */
	private Optional<Saved> replay(String uid, String saveRequestId, String hash) {
		return repository.findSaveRequest(uid, saveRequestId).map(r -> {
			if (!r.requestHash().equals(hash)) {
				throw CollectionErrors.requestIdReused();
			}
			SaveResponse response = new SaveResponse(r.result(), r.storyId(), r.siteId(), r.acquiredAt(),
					r.summaryResult(), true);
			return new Saved(response, RESULT_CREATED.equals(r.result()));
		});
	}

	/** 트랜잭션 안에서만 부른다. 네트워크 호출 없음. 예외가 나면 전부 롤백된다. */
	private Saved write(String uid, String saveRequestId, SaveRequest request, SiteStory story, String mode,
			String hash, AiSummaryBridge.Preview preview) {
		// 이미 모은 이야기의 재저장은 다시 들을 필요가 없다 (PRD: 기존 수집 항목은 재청취 불필요).
		if (repository.acquiredAt(uid, story.storyId()).isEmpty()) {
			requireEligible(story.storyId(), request.listening());
		}
		String summaryResult = SUMMARY_NONE;
		if (preview != null) {
			if (!story.storyId().equals(preview.storyId()) || !story.siteId().equals(preview.siteId())) {
				throw CollectionErrors.previewInvalid();
			}
			boolean existing = repository.hasSummary(uid, story.storyId());
			if (existing && !Boolean.TRUE.equals(request.replaceConfirmed())) {
				throw CollectionErrors.replaceConfirmRequired();
			}
			List<String> sourceIds = preview.sources().stream().map(AiTypes.Source::sourceId).distinct().toList();
			repository.upsertSummary(uid, story.storyId(), preview.text(), mapper.writeValueAsString(sourceIds),
					mapper.writeValueAsString(preview.sources()), preview.previewId());
			summaryResult = existing ? SUMMARY_REPLACED : SUMMARY_SAVED;
		}
		boolean created = repository.insertIfAbsent(uid, story.storyId());
		String acquiredAt = repository.acquiredAt(uid, story.storyId()).orElseThrow();
		String result = created ? RESULT_CREATED : RESULT_ALREADY_COLLECTED;
		repository.recordSaveRequest(uid, saveRequestId, hash, story.storyId(), mode, result, summaryResult, acquiredAt);
		return new Saved(new SaveResponse(result, story.storyId(), story.siteId(), acquiredAt, summaryResult, false),
				created);
	}

	/** 재전송 판별용 요청 내용 지문. 원문은 저장하지 않는다. */
	private String requestHash(String storyId, String mode, String previewId, boolean replaceConfirmed,
			CollectionDtos.Listening listening) {
		String canonical = mapper.writeValueAsString(Arrays.asList(storyId, mode, previewId, replaceConfirmed,
				listening == null ? null : listening.durationMs(), listening == null ? null : listening.segments()));
		try {
			byte[] digest = MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(digest);
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

	/** 고유 청취율 80% 이상만 처음 저장을 허용한다. 청취 기록이 없으면 저장할 수 없다. */
	private void requireEligible(String storyId, CollectionDtos.Listening listening) {
		if (listening == null) {
			throw CollectionErrors.notEligible();
		}
		listeningPolicy.requireSupportedDuration(storyId, listening.durationMs());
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
