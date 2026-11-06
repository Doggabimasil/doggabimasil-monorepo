package kr.doggabi.server.collection;

import kr.doggabi.server.auth.TokenVerifier;
import kr.doggabi.server.auth.VerifiedToken;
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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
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

	@BeforeEach
	void clean() {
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

	/** 음원 10초 중 처음부터 끝까지 들은 저장 요청. */
	private static String storyOnly(String storyId) {
		return listened(storyId, "[[0,10000]]");
	}

	private static String listened(String storyId, String segments) {
		return """
				{"saveRequestId":"%s","storyId":"%s","mode":"STORY_ONLY",
				 "listening":{"durationMs":10000,"segments":%s}}""".formatted(UUID.randomUUID(), storyId, segments);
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
				.andExpect(jsonPath("$.summary").doesNotExist());
		// 다른 회원 · 아직 안 모은 이야기 · 없는 이야기는 모두 같은 404 (T-COLL-10)
		detail("t2", JN).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("COLL_NOT_FOUND"));
		detail("t1", "UIREUNG-01").andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("COLL_NOT_FOUND"));
		detail("t1", "nope").andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("COLL_NOT_FOUND"));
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
		save("t1", """
				{"saveRequestId":"r1","storyId":"%s","mode":"WITH_SUMMARY","summaryPreviewId":"p1"}""".formatted(JN))
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("COLL_MODE_UNSUPPORTED"));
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
				{"saveRequestId":"r1","storyId":"%s","listening":{"durationMs":10000,"segments":[[0,10000]]}}""".formatted(JN))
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

}
