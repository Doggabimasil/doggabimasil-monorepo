package kr.doggabi.server.visit;

import kr.doggabi.server.auth.TokenVerifier;
import kr.doggabi.server.auth.VerifiedToken;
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

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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

    private static final String EVENT = "f88d31bf-9c45-4a44-8eb6-e7f6b17f7959";

    @BeforeEach void reset() {
        jdbc.update("DELETE FROM visits");
        jdbc.update("DELETE FROM users");
        jdbc.update("""
                INSERT OR IGNORE INTO stories (story_id, site_id, seq, title, script) VALUES
                ('JEONGNEUNG-01','JEONGNEUNG',1,'정릉 이야기',''),('UIREUNG-01','UIREUNG',1,'의릉 이야기','')
                """);
        given(verifier.verify(anyString())).willThrow(new TokenVerifier.InvalidTokenException("bad", null));
        jdbc.update("""
                INSERT INTO users(uid,nickname,provider,terms_version,agreed_at,age_confirmed)
                VALUES('u1','해설 검증','email','draft-2026-11','2026-11-18T00:00:00Z',1)
                """);
        willReturn(new VerifiedToken("u1", "test@example.invalid", true, "email", null)).given(verifier).verify("a");
    }

    private org.springframework.test.web.servlet.ResultActions start(String event, String site, String story) throws Exception {
        return mvc.perform(post("/api/v1/narration-starts").header("Authorization", "Bearer a")
                .contentType("application/json")
                .content("{\"eventId\":\"" + event + "\",\"siteId\":\"" + site + "\",\"storyId\":\"" + story + "\"}"));
    }

    @Test void firstStartIsCreatedAndTheSameEventReplaysWithoutASecondVisit() throws Exception {
        start(EVENT, "JEONGNEUNG", "JEONGNEUNG-01").andExpect(status().isCreated())
                .andExpect(jsonPath("$.siteId").value("JEONGNEUNG")).andExpect(jsonPath("$.storyId").value("JEONGNEUNG-01"));
        start(EVENT, "JEONGNEUNG", "JEONGNEUNG-01").andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM visits WHERE uid='u1'", Integer.class)).isEqualTo(1);
    }

    @Test void reusedEventForAnotherStoryConflictsAndUnknownOrMismatchedStoryIsNotFound() throws Exception {
        start(EVENT, "JEONGNEUNG", "JEONGNEUNG-01").andExpect(status().isCreated());
        start(EVENT, "UIREUNG", "UIREUNG-01").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("NARRATION_START_ID_REUSED"));
        start("0b6e5f3a-1c2d-4e5f-8a9b-0c1d2e3f4a5b", "UIREUNG", "JEONGNEUNG-01").andExpect(status().isNotFound());
        start("1b6e5f3a-1c2d-4e5f-8a9b-0c1d2e3f4a5b", "NOWHERE", "NOWHERE-01").andExpect(status().isNotFound());
    }

    @Test void requestWithoutAValidTokenIsRejected() throws Exception {
        mvc.perform(post("/api/v1/narration-starts").contentType("application/json")
                .content("{\"eventId\":\"" + EVENT + "\",\"siteId\":\"JEONGNEUNG\",\"storyId\":\"JEONGNEUNG-01\"}"))
                .andExpect(status().isUnauthorized());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM visits", Integer.class)).isZero();
    }
}
