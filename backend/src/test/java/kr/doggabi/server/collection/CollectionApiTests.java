package kr.doggabi.server.collection;

import kr.doggabi.server.ai.AiSummaryBridge;
import kr.doggabi.server.ai.AiTypes;
import kr.doggabi.server.auth.TokenVerifier;
import kr.doggabi.server.auth.VerifiedToken;
import org.mockito.invocation.InvocationOnMock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 도감 API (도감 명세 v0.2 8장 테스트 케이스 중 서버에서 확인할 수 있는 것). */
@SpringBootTest
@AutoConfigureMockMvc
class CollectionApiTests {

	private static final String JN = "JEONGNEUNG-01";

	@DynamicPropertySource
	static void dbPath(DynamicPropertyRegistry registry) throws IOException {
		Path dir = Files.createDirectories(Path.of("build", "test-db").toAbsolutePath());
		registry.add("doggabi.db.path", () -> dir.resolve(UUID.randomUUID() + ".db").toString());
	}

	@MockitoBean
	TokenVerifier tokenVerifier;

	@Autowired
	MockMvc mvc;

	@Autowired
	JdbcTemplate jdbc;

	/**
	 * 요약 미리보기 검증은 AI 담당(AiApiTests)이 확인한다. 여기서는 브리지 계약만 흉내 낸다:
	 * 트랜잭션을 열고 → 재전송 확인 → 미리보기(본인 · 이야기) 확인 → 쓰기 → 커밋 성공 후에만 미리보기 소비.
	 */
	@MockitoBean
	AiSummaryBridge bridge;

	@Autowired
	PlatformTransactionManager transactionManager;

	private final Map<String, AiSummaryBridge.Preview> previews = new ConcurrentHashMap<>();
	private final Map<String, String> previewOwners = new ConcurrentHashMap<>();

	@BeforeEach
	void clean() {
		jdbc.update("DELETE FROM collection_save_requests");
		jdbc.update("DELETE FROM chat_summaries");
		jdbc.update("DELETE FROM collection");
		jdbc.update("DELETE FROM rag_chunks WHERE chunk_id LIKE 'test-%'");
		jdbc.update("DELETE FROM users");
		// 이야기 콘텐츠는 마이그레이션에 없으므로 테스트가 직접 넣는다 (로컬 실행은 CollectionLocalSeed).
		jdbc.update("""
				INSERT OR IGNORE INTO stories (story_id, site_id, seq, title, script) VALUES
				  ('JEONGNEUNG-01', 'JEONGNEUNG', 1, '도성 밖으로 옮겨진 능', 't'),
				  ('UIREUNG-01', 'UIREUNG', 1, '위아래로 놓인 두 봉분', 't'),
				  ('SIMWOOJANG-01', 'SIMWOOJANG', 1, '북쪽을 향한 집', 't'),
				  ('test-demo', 'JEONGNEUNG', 999, '연동 테스트용', 't')""");
		given(tokenVerifier.verify(anyString())).willThrow(new TokenVerifier.InvalidTokenException("bad", null));
		previews.clear();
		previewOwners.clear();
		given(bridge.commit(anyString(), anyString(), anyString(), any(), any())).willAnswer(this::fakeCommit);
	}

	@SuppressWarnings("unchecked")
	private Object fakeCommit(InvocationOnMock call) {
		String uid = call.getArgument(0);
		String storyId = call.getArgument(1);
		String previewId = call.getArgument(2);
		Supplier<Optional<Object>> replay = call.getArgument(3);
		Function<AiSummaryBridge.Preview, Object> write = call.getArgument(4);
		boolean[] consumed = {false};
		Object result = new TransactionTemplate(transactionManager).execute(status -> {
			Optional<Object> previous = replay.get();
			if (previous.isPresent()) {
				return previous.get();
			}
			AiSummaryBridge.Preview p = previews.get(previewId);
			if (p == null || !uid.equals(previewOwners.get(previewId)) || !p.storyId().equals(storyId)) {
				throw invalidPreview();
			}
			Object saved = write.apply(p);
			consumed[0] = true;
			return saved;
		});
		if (consumed[0]) {
			previews.remove(previewId);
		}
		return result;
	}

	/** 브리지의 InvalidPreview는 생성자가 패키지 전용이라 테스트에서는 리플렉션으로 만든다. */
	private static RuntimeException invalidPreview() {
		try {
			var constructor = AiSummaryBridge.InvalidPreview.class.getDeclaredConstructor();
			constructor.setAccessible(true);
			return constructor.newInstance();
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException(e);
		}
	}

	/** 서버가 발급한 것처럼 미리보기를 만든다. 본문 · 출처는 앱이 보내지 않고 서버 값만 저장돼야 한다. */
	private void preview(String previewId, String ownerUid, String text) {
		previews.put(previewId, new AiSummaryBridge.Preview(previewId, "context-1", "session-1", "JEONGNEUNG", JN, text,
				List.of(new AiTypes.Source("src-jn-01", List.of("chunk-a", "chunk-b"), "서울 정릉", "국가유산청",
						"https://example.org/jeongneung", "검수 근거 발췌")),
				List.of("answer-1"), "content-v1", "2099-01-01T00:00:00.000Z", "VERIFIED_FACT_EXTRACT_V1"));
		previewOwners.put(previewId, ownerUid);
	}

	private static String withSummary(String saveRequestId, String previewId, boolean replaceConfirmed, String segments) {
		return """
				{"saveRequestId":"%s","storyId":"%s","mode":"WITH_SUMMARY","summaryPreviewId":"%s",
				 "replaceConfirmed":%s,"listening":{"durationMs":1128720,"segments":%s}}"""
				.formatted(saveRequestId, JN, previewId, replaceConfirmed, bundleSegments(segments));
	}

	private static String storyOnlyWithId(String saveRequestId, String segments) {
		return """
				{"saveRequestId":"%s","storyId":"%s","mode":"STORY_ONLY",
				 "listening":{"durationMs":1128720,"segments":%s}}""".formatted(saveRequestId, JN, bundleSegments(segments));
	}

    private static String bundleSegments(String segments) {
        var m = java.util.regex.Pattern.compile("[0-9]+").matcher(segments);
        StringBuilder out = new StringBuilder();
        while (m.find()) m.appendReplacement(out, Long.toString(Long.parseLong(m.group()) * 1_128_720L / 10_000L));
        m.appendTail(out);
        return out.toString();
    }

	private int count(String sql) {
		return jdbc.queryForObject(sql, Integer.class);
	}

	/** 등록 회원 + 토큰 준비. 회원 등록 API는 MemberApiTests에서 확인하므로 여기서는 행을 바로 넣는다. */
	private void member(String raw, String uid, boolean emailVerified) {
		jdbc.update("""
				INSERT INTO users (uid, nickname, provider, terms_version, agreed_at, age_confirmed)
				VALUES (?, '마실친구', 'email', 'draft-2026-11', '2026-11-01T00:00:00Z', 1)""", uid);
		willReturn(new VerifiedToken(uid, uid + "@example.com", emailVerified, VerifiedToken.PROVIDER_EMAIL, null))
				.given(tokenVerifier).verify(raw);
	}

	private ResultActions list(String raw) throws Exception {
		return mvc.perform(get("/api/v1/collection").header("Authorization", "Bearer " + raw));
	}

	private ResultActions detail(String raw, String storyId) throws Exception {
		return mvc.perform(get("/api/v1/collection/" + storyId).header("Authorization", "Bearer " + raw));
	}

	private ResultActions save(String raw, String json) throws Exception {
		return mvc.perform(post("/api/v1/collection/saves").header("Authorization", "Bearer " + raw)
				.contentType(MediaType.APPLICATION_JSON).content(json));
	}

	/** 전체 묶음 100% 청취 fixture. 입력 구간은 0~10000 비율로 지정한다. */
	private static String storyOnly(String storyId) {
		return listened(storyId, "[[0,10000]]");
	}

	private static String listened(String storyId, String segments) {
		return """
				{"saveRequestId":"%s","storyId":"%s","mode":"STORY_ONLY",
				 "listening":{"durationMs":1128720,"segments":%s}}""".formatted(UUID.randomUUID(), storyId, bundleSegments(segments));
	}

	@Test
	void newMemberSeesThreeEmptySlotsInSiteOrder() throws Exception {
		member("t1", "u1", true);
		list("t1").andExpect(status().isOk())
				.andExpect(jsonPath("$.collectedCount").value(0))
				.andExpect(jsonPath("$.totalCount").value(3))
				.andExpect(jsonPath("$.slots[0].siteId").value("JEONGNEUNG"))
				.andExpect(jsonPath("$.slots[0].storyId").value(JN))
				.andExpect(jsonPath("$.slots[0].persona").value("신덕왕후"))
				.andExpect(jsonPath("$.slots[0].collected").value(false))
				.andExpect(jsonPath("$.slots[1].siteId").value("UIREUNG"))
				.andExpect(jsonPath("$.slots[2].siteId").value("SIMWOOJANG"));
	}

	@Test
	void savingTwiceKeepsOneItemAndFirstAcquiredAt() throws Exception {
		member("t1", "u1", true);
		save("t1", storyOnly(JN)).andExpect(status().isCreated())
				.andExpect(jsonPath("$.result").value("CREATED"))
				.andExpect(jsonPath("$.siteId").value("JEONGNEUNG"))
				.andExpect(jsonPath("$.replayed").value(false));

		// 첫 저장 시각을 과거로 고정한 뒤 다시 저장 → 획득일이 바뀌지 않아야 한다 (COLL02)
		jdbc.update("UPDATE collection SET acquired_at = '2026-11-01T09:00:00Z' WHERE uid = 'u1'");
		save("t1", storyOnly(JN)).andExpect(status().isOk())
				.andExpect(jsonPath("$.result").value("ALREADY_COLLECTED"))
				.andExpect(jsonPath("$.acquiredAt").value("2026-11-01T09:00:00Z"));

		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM collection WHERE uid = 'u1'", Integer.class)).isEqualTo(1);
		list("t1").andExpect(jsonPath("$.collectedCount").value(1))
				.andExpect(jsonPath("$.slots[0].collected").value(true))
				.andExpect(jsonPath("$.slots[0].acquiredAt").value("2026-11-01T09:00:00Z"))
				.andExpect(jsonPath("$.slots[1].collected").value(false));
	}

	@Test
	void detailWithoutSummaryAndHiddenFromOtherMembers() throws Exception {
		member("t1", "u1", true);
		member("t2", "u2", true);
		save("t1", storyOnly(JN)).andExpect(status().isCreated());

		detail("t1", JN).andExpect(status().isOk())
				.andExpect(jsonPath("$.storyId").value(JN))
				.andExpect(jsonPath("$.siteName").value("정릉"))
				.andExpect(jsonPath("$.summary").doesNotExist())
				.andExpect(jsonPath("$.storySources[0].sourceId").value("H-J1"))
				.andExpect(jsonPath("$.storySources[0].title").value("국가유산청 국가유산 디지털 서비스 · 서울 정릉"))
				.andExpect(jsonPath("$.storySources[0].url").value(
						"https://digital.khs.go.kr/heri/heriDetail.do?ctptNo=1331102080000&ctptUid=13898859675510300826"));
		verify(bridge, never()).commit(anyString(), anyString(), anyString(), any(), any());
		// 다른 회원 · 아직 안 모은 이야기 · 없는 이야기는 모두 같은 404 (T-COLL-10)
		detail("t2", JN).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("COLL_NOT_FOUND"));
		detail("t1", "UIREUNG-01").andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("COLL_NOT_FOUND"));
		detail("t1", "nope").andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("COLL_NOT_FOUND"));
	}

	@Test
	void anotherStoryNeverReceivesJeongneungNarrationSources() throws Exception {
		member("t1", "u1", true);
		jdbc.update("INSERT INTO collection(uid,story_id) VALUES('u1','UIREUNG-01')");
		detail("t1", "UIREUNG-01").andExpect(status().isOk())
				.andExpect(jsonPath("$.storySources").isEmpty())
				.andExpect(jsonPath("$.summary").doesNotExist());
	}

	@Test
	void detailShowsSavedSummaryWithSourcesInOrder() throws Exception {
		member("t1", "u1", true);
		save("t1", storyOnly(JN)).andExpect(status().isCreated());
		jdbc.update("""
				INSERT INTO rag_chunks (chunk_id, site_id, content, source_title, source_url, collected_at)
				VALUES ('test-jn-1', 'JEONGNEUNG', '내용', '서울 정릉', 'https://example.com/jn', '2026-11-01')""");
		jdbc.update("""
				INSERT INTO chat_summaries (uid, story_id, summary, source_ids)
				VALUES ('u1', ?, '옛 정릉의 병풍석은 광통교 복구에 쓰였어요.', '["test-jn-1","test-gone"]')""", JN);

		list("t1").andExpect(jsonPath("$.slots[0].summary.updatedAt").exists());
		detail("t1", JN).andExpect(status().isOk())
				.andExpect(jsonPath("$.summary.text").value("옛 정릉의 병풍석은 광통교 복구에 쓰였어요."))
				.andExpect(jsonPath("$.storySources[0].sourceId").value("H-J1"))
				.andExpect(jsonPath("$.summary.sources.length()").value(2))
				.andExpect(jsonPath("$.summary.sources[0].sourceId").value("test-jn-1"))
				.andExpect(jsonPath("$.summary.sources[0].title").value("서울 정릉"))
				.andExpect(jsonPath("$.summary.sources[1].sourceId").value("test-gone"))
				.andExpect(jsonPath("$.summary.sources[1].url").doesNotExist());
	}

	@Test
	void rejectsUnknownStoryUnsupportedModeAndBadBody() throws Exception {
		member("t1", "u1", true);
		save("t1", storyOnly("NOPE-01")).andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("COLL_STORY_NOT_FOUND"));
		// 연동 테스트용 이야기(seq 999)는 도감 칸이 아니므로 저장할 수 없다
		save("t1", storyOnly("test-demo")).andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("COLL_STORY_NOT_FOUND"));
		// 요약 저장인데 미리보기 ID가 없거나, 이야기만 저장인데 미리보기 ID가 있으면 형식 오류
		save("t1", """
				{"saveRequestId":"r1","storyId":"%s","mode":"WITH_SUMMARY"}""".formatted(JN))
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("REQUEST_INVALID"));
		save("t1", """
				{"saveRequestId":"r1","storyId":"%s","mode":"STORY_ONLY","summaryPreviewId":"p1"}""".formatted(JN))
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("REQUEST_INVALID"));
		save("t1", """
				{"saveRequestId":"r2","storyId":"%s","mode":"SOMETHING"}""".formatted(JN))
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("REQUEST_INVALID"));
		save("t1", """
				{"storyId":"%s"}""".formatted(JN))
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("REQUEST_INVALID"));
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM collection", Integer.class)).isZero();
	}

	@Test
	void modeDefaultsToStoryOnly() throws Exception {
		member("t1", "u1", true);
		save("t1", """
				{"saveRequestId":"r1","storyId":"%s","listening":{"durationMs":1128720,"segments":[[0,1128720]]}}""".formatted(JN))
				.andExpect(status().isCreated()).andExpect(jsonPath("$.result").value("CREATED"));
	}

	@Test
	void firstSaveNeedsEightyPercentOfDistinctAudio() throws Exception {
		member("t1", "u1", true);
		// 청취 기록 없이 API를 직접 불러도 저장되지 않는다
		save("t1", """
				{"saveRequestId":"r1","storyId":"%s","mode":"STORY_ONLY"}""".formatted(JN))
				.andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("COLL_NOT_ELIGIBLE"));
		// 79% → 저장 불가 (T-COLL-02)
		save("t1", listened(JN, "[[0,7900]]"))
				.andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("COLL_NOT_ELIGIBLE"));
		// 앞부분을 여러 번 들어도 한 번만 센다 (50%를 세 번 = 50%)
		save("t1", listened(JN, "[[0,5000],[0,5000],[1000,5000]]"))
				.andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("COLL_NOT_ELIGIBLE"));
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM collection", Integer.class)).isZero();
		// 건너뛴 구간이 있어도 서로 다른 구간 합이 80%면 저장 (0~3초 + 5~10초 = 8초)
		save("t1", listened(JN, "[[5000,10000],[0,3000]]"))
				.andExpect(status().isCreated()).andExpect(jsonPath("$.result").value("CREATED"));
	}

    @Test void basicNarrationAloneNeverUnlocksTheNewCollectionBundle() throws Exception {
        member("t1", "u1", true);
        for (String listening : List.of(
                "{\"durationMs\":194020,\"segments\":[[0,194020]]}",
                "{\"durationMs\":1128720,\"segments\":[[0,194020],[0,194020],[0,194020]]}")) {
            save("t1", "{\"saveRequestId\":\""+UUID.randomUUID()+"\",\"storyId\":\""+JN+"\",\"listening\":"+listening+"}")
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("COLL_NOT_ELIGIBLE"));
        }
        assertThat(count("SELECT COUNT(*) FROM collection")).isZero();
    }

    /** 영어·중국어 해설은 음원 길이가 달라, 그 언어 묶음의 전체 길이로 보낸 청취 기록도 받는다. */
    @Test void aListeningRecordOfAnotherLanguagesAudioIsAccepted() throws Exception {
        member("t1", "u1", true);
        for (String language : CollectionListeningPolicy.AUDIO_LANGUAGES) {
            long total;
            try (var in = getClass().getResourceAsStream("/collection/i18n/" + language + "/jeongneung-listening-bundle.json")) {
                total = new tools.jackson.databind.json.JsonMapper().readTree(in).path("totalDurationMs").asLong();
            }
            assertThat(total).isNotEqualTo(1128720L);
            save("t1", bundleSave(JN, total, total * 4 / 5 - 1)).andExpect(status().isForbidden());
            save("t1", bundleSave(JN, total + 1, total + 1)).andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("COLL_NOT_ELIGIBLE"));
        }
        long english;
        try (var in = getClass().getResourceAsStream("/collection/i18n/en/jeongneung-listening-bundle.json")) {
            english = new tools.jackson.databind.json.JsonMapper().readTree(in).path("totalDurationMs").asLong();
        }
        save("t1", bundleSave(JN, english, (english * 4 + 4) / 5)).andExpect(status().isCreated());
        assertThat(count("SELECT COUNT(*) FROM collection WHERE uid = 'u1'")).isEqualTo(1);
    }

    @Test void exactBundleEightyPercentBoundaryIsEnforced() throws Exception {
        member("t1", "u1", true);
        for (long covered : new long[]{902975, 902976}) {
            var response = save("t1", "{\"saveRequestId\":\""+UUID.randomUUID()+"\",\"storyId\":\""+JN
                +"\",\"listening\":{\"durationMs\":1128720,\"segments\":[[0,"+covered+"]]}}");
            response.andExpect(covered == 902976 ? status().isCreated() : status().isForbidden());
        }
    }

	@Test
	void alreadyCollectedStoryDoesNotNeedListeningAgain() throws Exception {
		member("t1", "u1", true);
		save("t1", storyOnly(JN)).andExpect(status().isCreated());
		save("t1", """
				{"saveRequestId":"r2","storyId":"%s","mode":"STORY_ONLY"}""".formatted(JN))
				.andExpect(status().isOk()).andExpect(jsonPath("$.result").value("ALREADY_COLLECTED"));
	}

	@Test
	void malformedListeningIsRejected() throws Exception {
		member("t1", "u1", true);
		save("t1", listened(JN, "[[0,20000]]"))   // 음원 길이를 넘는 구간
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("REQUEST_INVALID"));
		save("t1", listened(JN, "[[5000,1000]]"))  // 끝이 시작보다 앞
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("REQUEST_INVALID"));
		save("t1", listened(JN, "[[0]]"))
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("REQUEST_INVALID"));
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM collection", Integer.class)).isZero();
	}

	@Test
	void personalAuthRulesApply() throws Exception {
		mvc.perform(get("/api/v1/collection")).andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("AUTH_REQUIRED"));
		member("unverified", "u3", false);
		list("unverified").andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("AUTH_EMAIL_NOT_VERIFIED"));
		save("unverified", storyOnly(JN)).andExpect(status().isForbidden());
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM collection", Integer.class)).isZero();
	}

	@Test
	void deletingMemberRemovesCollection() throws Exception {
		member("t1", "u1", true);
		save("t1", storyOnly(JN)).andExpect(status().isCreated());
		jdbc.update("DELETE FROM users WHERE uid = 'u1'");
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM collection", Integer.class)).isZero();
		assertThat(count("SELECT COUNT(*) FROM collection_save_requests")).isZero();
	}
    @Test
    void summarySourceSnapshotUsesManifestSourceIdWithoutAChunkRow() throws Exception {
        member("snapshot-user-token", "snapshot-user", true);
        jdbc.update("INSERT INTO collection(uid,story_id) VALUES('snapshot-user',?)", JN);
        jdbc.update("INSERT INTO chat_summaries(uid,story_id,summary,source_ids,sources_json,preview_id) VALUES('snapshot-user',?,'검증된 요약','[\"manifest-source-01\"]',?, 'preview-test')", JN,
                "[{\"sourceId\":\"manifest-source-01\",\"title\":\"검증 출처\",\"url\":\"https://example.org/reviewed\"}]");
        detail("snapshot-user-token", JN).andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.sources[0].sourceId").value("manifest-source-01"))
                .andExpect(jsonPath("$.summary.sources[0].title").value("검증 출처"))
                .andExpect(jsonPath("$.summary.sources[0].url").value("https://example.org/reviewed"));
    }

	// --- 재전송 · 중복 저장 (민섭 6번) ---

	@Test
	void resendingTheSameSaveReturnsFirstResultOnce() throws Exception {
		member("t1", "u1", true);
		String body = storyOnlyWithId("same-1", "[[0,10000]]");
		save("t1", body).andExpect(status().isCreated())
				.andExpect(jsonPath("$.result").value("CREATED"))
				.andExpect(jsonPath("$.summary").value("NONE"))
				.andExpect(jsonPath("$.replayed").value(false));
		String acquiredAt = jdbc.queryForObject("SELECT acquired_at FROM collection WHERE uid = 'u1'", String.class);
		// 응답만 끊긴 경우의 재전송 · 두 번 탭: 같은 결과(CREATED)지만 replayed=true → 앱은 팝업을 다시 띄우지 않는다
		save("t1", body).andExpect(status().isCreated())
				.andExpect(jsonPath("$.result").value("CREATED"))
				.andExpect(jsonPath("$.acquiredAt").value(acquiredAt))
				.andExpect(jsonPath("$.replayed").value(true));
		assertThat(count("SELECT COUNT(*) FROM collection")).isEqualTo(1);
		assertThat(count("SELECT COUNT(*) FROM collection_save_requests")).isEqualTo(1);
	}

	@Test
	void sameRequestIdWithDifferentContentIsRejected() throws Exception {
		member("t1", "u1", true);
		save("t1", storyOnlyWithId("same-2", "[[0,10000]]")).andExpect(status().isCreated());
		save("t1", storyOnlyWithId("same-2", "[[0,9000]]"))
				.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("COLL_REQUEST_ID_REUSED"));
		save("t1", """
				{"saveRequestId":"same-2","storyId":"UIREUNG-01","listening":{"durationMs":10000,"segments":[[0,10000]]}}""")
				.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("COLL_REQUEST_ID_REUSED"));
		// 다른 회원은 같은 ID를 써도 서로 영향이 없다
		member("t2", "u2", true);
		save("t2", storyOnlyWithId("same-2", "[[0,10000]]")).andExpect(status().isCreated())
				.andExpect(jsonPath("$.replayed").value(false));
	}

	@Test
	void failedSaveIsNotRecordedSoTheSameIdCanBeRetried() throws Exception {
		member("t1", "u1", true);
		save("t1", storyOnlyWithId("retry-1", "[[0,7900]]")).andExpect(status().isForbidden());
		assertThat(count("SELECT COUNT(*) FROM collection_save_requests")).isZero();
		save("t1", storyOnlyWithId("retry-1", "[[0,8000]]")).andExpect(status().isCreated())
				.andExpect(jsonPath("$.result").value("CREATED"));
	}

	// --- 대화 요약도 저장 (민섭 5 · 7 · 8번) ---

	@Test
	void summarySaveStoresServerPreviewWithSourcesAndShowsThemAgain() throws Exception {
		member("t1", "u1", true);
		preview("preview-1", "u1", "정릉은 처음에 도성 안 정동에 있었어요.");
		save("t1", withSummary("sum-1", "preview-1", false, "[[0,10000]]")).andExpect(status().isCreated())
				.andExpect(jsonPath("$.result").value("CREATED"))
				.andExpect(jsonPath("$.summary").value("SAVED"))
				.andExpect(jsonPath("$.replayed").value(false));

		var row = jdbc.queryForMap("SELECT summary, source_ids, sources_json, preview_id FROM chat_summaries WHERE uid = 'u1'");
		assertThat(row.get("summary")).isEqualTo("정릉은 처음에 도성 안 정동에 있었어요.");
		assertThat(row.get("source_ids")).isEqualTo("[\"src-jn-01\"]");
		assertThat((String) row.get("sources_json")).contains("\"publisher\":\"국가유산청\"").contains("chunk-a");
		assertThat(row.get("preview_id")).isEqualTo("preview-1");

		list("t1").andExpect(jsonPath("$.slots[0].summary.updatedAt").exists());
		detail("t1", JN).andExpect(status().isOk())
				.andExpect(jsonPath("$.summary.text").value("정릉은 처음에 도성 안 정동에 있었어요."))
				.andExpect(jsonPath("$.summary.sources.length()").value(1))
				.andExpect(jsonPath("$.summary.sources[0].sourceId").value("src-jn-01"))
				.andExpect(jsonPath("$.summary.sources[0].title").value("서울 정릉"))
				.andExpect(jsonPath("$.summary.sources[0].url").value("https://example.org/jeongneung"));

		// 미리보기는 소비됐지만, 같은 요청의 재전송은 재전송 기록으로 처음 결과를 돌려받는다 (410이 아님)
		assertThat(previews).doesNotContainKey("preview-1");
		save("t1", withSummary("sum-1", "preview-1", false, "[[0,10000]]")).andExpect(status().isCreated())
				.andExpect(jsonPath("$.summary").value("SAVED"))
				.andExpect(jsonPath("$.replayed").value(true));
		// 소비된 미리보기를 새 요청으로 다시 쓰면 거절
		save("t1", withSummary("sum-2", "preview-1", true, "[[0,10000]]"))
				.andExpect(status().isGone()).andExpect(jsonPath("$.code").value("COLL_PREVIEW_INVALID"));
		assertThat(count("SELECT COUNT(*) FROM chat_summaries")).isEqualTo(1);
	}

	@Test
	void replacingSummaryNeedsConfirmationAndCancelKeepsTheOldOne() throws Exception {
		member("t1", "u1", true);
		preview("preview-old", "u1", "처음 남긴 요약");
		save("t1", withSummary("rep-1", "preview-old", false, "[[0,10000]]")).andExpect(status().isCreated());
		jdbc.update("UPDATE collection SET acquired_at = '2026-11-01T09:00:00Z' WHERE uid = 'u1'");
		jdbc.update("UPDATE chat_summaries SET updated_at = '2026-11-01T09:00:00Z' WHERE uid = 'u1'");

		// 교체 확인 없이 보내면 409, 기존 요약은 그대로 (사용자가 「취소」를 고른 경우와 같다)
		preview("preview-new", "u1", "새로 남긴 요약");
		save("t1", withSummary("rep-2", "preview-new", false, "[[0,10000]]"))
				.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("COLL_REPLACE_CONFIRM_REQUIRED"));
		assertThat(jdbc.queryForObject("SELECT summary FROM chat_summaries WHERE uid = 'u1'", String.class))
				.isEqualTo("처음 남긴 요약");
		assertThat(previews).containsKey("preview-new");   // 롤백 → 미리보기는 아직 쓸 수 있다

		// 「바꾸기」를 고르면 교체. 획득일은 처음 값, 요약 갱신일만 바뀐다. 이미 모은 이야기라 다시 들을 필요 없음
		save("t1", """
				{"saveRequestId":"rep-2","storyId":"%s","mode":"WITH_SUMMARY","summaryPreviewId":"preview-new","replaceConfirmed":true}"""
				.formatted(JN))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.result").value("ALREADY_COLLECTED"))
				.andExpect(jsonPath("$.summary").value("REPLACED"))
				.andExpect(jsonPath("$.acquiredAt").value("2026-11-01T09:00:00Z"));
		var row = jdbc.queryForMap("SELECT summary, preview_id, updated_at FROM chat_summaries WHERE uid = 'u1'");
		assertThat(row.get("summary")).isEqualTo("새로 남긴 요약");
		assertThat(row.get("preview_id")).isEqualTo("preview-new");
		assertThat(row.get("updated_at")).isNotEqualTo("2026-11-01T09:00:00Z");
	}

	@Test
	void invalidOrForeignPreviewIsRejectedButStoryOnlyStillWorks() throws Exception {
		member("t1", "u1", true);
		member("t2", "u2", true);
		preview("preview-u2", "u2", "다른 회원의 요약");
		// 신고 · 만료 · 세션 종료로 사라진 미리보기, 남의 미리보기는 모두 같은 410
		save("t1", withSummary("inv-1", "preview-gone", false, "[[0,10000]]"))
				.andExpect(status().isGone()).andExpect(jsonPath("$.code").value("COLL_PREVIEW_INVALID"));
		save("t1", withSummary("inv-2", "preview-u2", false, "[[0,10000]]"))
				.andExpect(status().isGone()).andExpect(jsonPath("$.code").value("COLL_PREVIEW_INVALID"));
		assertThat(count("SELECT COUNT(*) FROM collection")).isZero();
		assertThat(count("SELECT COUNT(*) FROM chat_summaries")).isZero();
		// 무효가 되어도 이야기만 저장은 할 수 있다
		save("t1", storyOnly(JN)).andExpect(status().isCreated()).andExpect(jsonPath("$.summary").value("NONE"));
	}

	@Test
	void summarySaveOfANewStoryStillNeedsEightyPercent() throws Exception {
		member("t1", "u1", true);
		preview("preview-79", "u1", "요약");
		save("t1", withSummary("lis-1", "preview-79", false, "[[0,7900]]"))
				.andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("COLL_NOT_ELIGIBLE"));
		assertThat(previews).containsKey("preview-79");
		assertThat(count("SELECT COUNT(*) FROM chat_summaries")).isZero();
		save("t1", withSummary("lis-1", "preview-79", false, "[[0,8000]]")).andExpect(status().isCreated())
				.andExpect(jsonPath("$.summary").value("SAVED"));
	}

	@Test
	void storyOnlySaveNeverTouchesAnExistingSummary() throws Exception {
		member("t1", "u1", true);
		preview("preview-keep", "u1", "남겨 둔 요약");
		save("t1", withSummary("keep-1", "preview-keep", false, "[[0,10000]]")).andExpect(status().isCreated());
		save("t1", storyOnly(JN)).andExpect(status().isOk())
				.andExpect(jsonPath("$.result").value("ALREADY_COLLECTED"))
				.andExpect(jsonPath("$.summary").value("NONE"));
		assertThat(jdbc.queryForObject("SELECT summary FROM chat_summaries WHERE uid = 'u1'", String.class))
				.isEqualTo("남겨 둔 요약");
	}

	@Test
	void uireungAndSimwoojangUseTheirOwnFullListeningBundles() throws Exception {
		member("t1", "u1", true);
		// 기본 해설 길이만 보낸 이전 앱 기록은 자격이 없다
		save("t1", bundleSave("UIREUNG-01", 162000, 162000))
				.andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("COLL_NOT_ELIGIBLE"));
		// 의릉 7편 812,200ms 중 80% (11/18 인물 말투 음성 재생성 기준)
		save("t1", bundleSave("UIREUNG-01", 812200, 649759)).andExpect(status().isForbidden());
		save("t1", bundleSave("UIREUNG-01", 812200, 649760)).andExpect(status().isCreated());
		// 심우장 7편 982,380ms 중 80%
		save("t1", bundleSave("SIMWOOJANG-01", 982380, 785904)).andExpect(status().isCreated());
		assertThat(count("SELECT COUNT(*) FROM collection WHERE uid = 'u1'")).isEqualTo(2);
	}

	private static String bundleSave(String storyId, long durationMs, long heardMs) {
		return """
				{"saveRequestId":"%s","storyId":"%s","mode":"STORY_ONLY",
				 "listening":{"durationMs":%d,"segments":[[0,%d]]}}""".formatted(UUID.randomUUID(), storyId, durationMs, heardMs);
	}

}
