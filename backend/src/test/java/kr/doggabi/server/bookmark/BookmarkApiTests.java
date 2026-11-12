package kr.doggabi.server.bookmark;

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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class BookmarkApiTests {
    private static final Path DB;
    static {
        try { DB=Files.createTempDirectory("bookmark-api-").resolve("test.db"); }
        catch (java.io.IOException e) { throw new ExceptionInInitializerError(e); }
    }
    @DynamicPropertySource static void properties(DynamicPropertyRegistry r) {
        r.add("doggabi.db.path",DB::toString);
        r.add("doggabi.firebase.credentials",()->"unused");
    }
    @MockitoBean TokenVerifier verifier;
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach void reset() {
        jdbc.update("DELETE FROM site_bookmarks");
        jdbc.update("DELETE FROM users");
        given(verifier.verify(anyString())).willThrow(new TokenVerifier.InvalidTokenException("bad",null));
    }
    private void member(String token,String uid,boolean verified) {
        jdbc.update("""
                INSERT INTO users(uid,nickname,provider,terms_version,agreed_at,age_confirmed)
                VALUES(?,'북마크 검증','email','draft-2026-11','2026-11-12T00:00:00Z',1)
                """,uid);
        willReturn(new VerifiedToken(uid,"test@example.invalid",verified,"email",null)).given(verifier).verify(token);
    }
    private MockHttpServletRequestBuilder token(MockHttpServletRequestBuilder request,String value) {
        return request.header("Authorization","Bearer "+value);
    }

    @Test void remoteSaveReplayAndDeleteAreIdempotentAndNeverCollectAStory() throws Exception {
        member("a","u1",true);
        mvc.perform(token(get("/api/v1/bookmarks"),"a")).andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty());
        mvc.perform(token(put("/api/v1/bookmarks/JEONGNEUNG"),"a")).andExpect(status().isOk())
                .andExpect(jsonPath("$.saved").value(true));
        jdbc.update("UPDATE site_bookmarks SET saved_at='2026-11-01T00:00:00Z' WHERE uid='u1'");
        mvc.perform(token(put("/api/v1/bookmarks/JEONGNEUNG"),"a")).andExpect(status().isOk())
                .andExpect(jsonPath("$.savedAt").value("2026-11-01T00:00:00Z"));
        mvc.perform(token(get("/api/v1/bookmarks"),"a")).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].siteId").value("JEONGNEUNG"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM collection",Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM chat_summaries",Integer.class)).isZero();
        for(int i=0;i<2;i++) mvc.perform(token(delete("/api/v1/bookmarks/JEONGNEUNG"),"a"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.saved").value(false));
        mvc.perform(token(get("/api/v1/bookmarks/JEONGNEUNG"),"a"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.saved").value(false));
    }

    @Test void ownershipAndUnknownPlaceCannotAlterAnotherUsersSavedSites() throws Exception {
        member("a","u1",true);member("b","u2",true);
        mvc.perform(token(put("/api/v1/bookmarks/UIREUNG"),"a")).andExpect(status().isOk());
        mvc.perform(token(get("/api/v1/bookmarks"),"b")).andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
        mvc.perform(token(delete("/api/v1/bookmarks/UIREUNG").param("uid","u1"),"b")).andExpect(status().isOk());
        mvc.perform(token(get("/api/v1/bookmarks/UIREUNG"),"a")).andExpect(status().isOk()).andExpect(jsonPath("$.saved").value(true));
        mvc.perform(token(put("/api/v1/bookmarks/UNKNOWN"),"a")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("BOOKMARK_SITE_NOT_FOUND"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM site_bookmarks",Integer.class)).isEqualTo(1);
    }

    @Test void personalAccessRejectsNoTokenGuestUnverifiedAndDeletingMember() throws Exception {
        mvc.perform(get("/api/v1/bookmarks")).andExpect(status().isUnauthorized());
        willReturn(new VerifiedToken("guest",null,false,null,null)).given(verifier).verify("guest");
        member("unverified","u1",false);member("deleting","u2",true);
        jdbc.update("UPDATE users SET status='deletion_pending' WHERE uid='u2'");
        for(String auth:new String[]{"guest","unverified","deleting"}) {
            mvc.perform(token(get("/api/v1/bookmarks"),auth)).andExpect(status().isForbidden());
            mvc.perform(token(put("/api/v1/bookmarks/JEONGNEUNG"),auth)).andExpect(status().isForbidden());
            mvc.perform(token(delete("/api/v1/bookmarks/JEONGNEUNG"),auth)).andExpect(status().isForbidden());
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM site_bookmarks",Integer.class)).isZero();
    }

    @Test void allThreePlacesAreSeparateAndFinalAccountDeletionCascades() throws Exception {
        member("a","u1",true);
        for(String site:new String[]{"JEONGNEUNG","UIREUNG","SIMWOOJANG"})
            mvc.perform(token(put("/api/v1/bookmarks/"+site),"a")).andExpect(status().isOk());
        mvc.perform(token(get("/api/v1/bookmarks"),"a")).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(3));
        jdbc.update("DELETE FROM users WHERE uid='u1'");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM site_bookmarks",Integer.class)).isZero();
    }
}
