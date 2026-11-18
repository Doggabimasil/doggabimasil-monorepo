package kr.doggabi.server.visit;

import kr.doggabi.server.auth.TokenVerifier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 해설 시작은 장소·이야기·날짜별 횟수로만 남고, 누가 시작했는지는 서버에 남지 않는다. */
@SpringBootTest
@AutoConfigureMockMvc
class NarrationStartApiTests {
    private static final Path DB;
    static {
        try { DB = Files.createTempDirectory("narration-start-api-").resolve("test.db"); }
        catch (java.io.IOException e) { throw new ExceptionInInitializerError(e); }
    }
    @DynamicPropertySource static void properties(DynamicPropertyRegistry r) {
        r.add("doggabi.db.path", DB::toString);
        r.add("doggabi.firebase.credentials", () -> "unused");
    }
    @MockitoBean TokenVerifier verifier;
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach void reset() {
        jdbc.update("DELETE FROM narration_start_counts");
        jdbc.update("""
                INSERT OR IGNORE INTO stories (story_id, site_id, seq, title, script) VALUES
                ('JEONGNEUNG-01','JEONGNEUNG',1,'정릉 이야기',''),('UIREUNG-01','UIREUNG',1,'의릉 이야기','')
                """);
    }

    private ResultActions start(String body, String authorization) throws Exception {
        var request = post("/api/v1/narration-starts").contentType("application/json").content(body);
        if (authorization != null) request.header("Authorization", authorization);
        return mvc.perform(request);
    }

    private int starts(String storyId) {
        Integer n = jdbc.queryForObject("SELECT COALESCE(SUM(starts),0) FROM narration_start_counts WHERE story_id=?",
                Integer.class, storyId);
        return n == null ? 0 : n;
    }

    @Test void startsAreCountedPerStoryWithoutAnyAccount() throws Exception {
        start("{\"siteId\":\"JEONGNEUNG\",\"storyId\":\"JEONGNEUNG-01\"}", null).andExpect(status().isNoContent());
        start("{\"siteId\":\"JEONGNEUNG\",\"storyId\":\"JEONGNEUNG-01\"}", null).andExpect(status().isNoContent());
        assertThat(starts("JEONGNEUNG-01")).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM narration_start_counts", Integer.class)).isEqualTo(1);
        var columns = jdbc.queryForList("SELECT name FROM pragma_table_info('narration_start_counts')", String.class);
        assertThat(columns).containsExactlyInAnyOrder("site_id", "story_id", "day", "starts");
    }

    @Test void oldAppRequestWithTokenAndEventIdIsCountedButTheTokenIsNeverRead() throws Exception {
        start("{\"eventId\":\"f88d31bf-9c45-4a44-8eb6-e7f6b17f7959\",\"siteId\":\"UIREUNG\",\"storyId\":\"UIREUNG-01\"}",
                "Bearer old-app-token").andExpect(status().isNoContent());
        assertThat(starts("UIREUNG-01")).isEqualTo(1);
        verifyNoInteractions(verifier);
    }

    @Test void unknownOrMismatchedStoryIsNotFoundAndNotCounted() throws Exception {
        start("{\"siteId\":\"UIREUNG\",\"storyId\":\"JEONGNEUNG-01\"}", null)
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NARRATION_STORY_NOT_FOUND"));
        start("{\"siteId\":\"NOWHERE\",\"storyId\":\"NOWHERE-01\"}", null).andExpect(status().isNotFound());
        start("{\"siteId\":\"JEONGNEUNG\"}", null).andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM narration_start_counts", Integer.class)).isZero();
    }

    @Test void personalVisitTableNoLongerExists() {
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sqlite_master WHERE type='table' AND name='visits'",
                Integer.class)).isZero();
    }
}
