package kr.doggabi.server.site;

import kr.doggabi.server.auth.TokenVerifier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class SiteApiTests {
    private static final Path DB = Path.of("build", "test-db", "sites-" + UUID.randomUUID() + ".db").toAbsolutePath();

    @DynamicPropertySource
    static void dbPath(DynamicPropertyRegistry registry) throws IOException {
        Files.createDirectories(DB.getParent());
        registry.add("doggabi.db.path", DB::toString);
    }

    @MockitoBean TokenVerifier tokenVerifier;
    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean PublicVisitingCatalog visiting;
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired JsonMapper mapper;

    @BeforeEach
    void removeStories() { jdbc.update("DELETE FROM stories"); }

    private JsonNode snapshot() throws Exception {
        var response = mvc.perform(get("/api/v1/sites")).andExpect(status().isOk()).andReturn().getResponse();
        return mapper.readTree(new String(response.getContentAsByteArray(), StandardCharsets.UTF_8));
    }

    private void story(String id, String site, int seq, String title) {
        jdbc.update("INSERT INTO stories (story_id, site_id, seq, title, script, audio_path) VALUES (?,?,?,?,?,?)",
                id, site, seq, title, "비공개 본문", "/private/audio.wav");
    }

    @Test
    void allowsPublicBrowsingWithoutAuthenticationOrPresence() throws Exception {
        JsonNode result = snapshot();
        assertEquals(1, result.path("schemaVersion").asInt());
        assertTrue(result.path("contentVersion").asString().matches("sites-v1-[0-9a-f]{16}"));
        var items = result.path("items");
        assertEquals(3, items.size());
        String[] ids = {"JEONGNEUNG", "UIREUNG", "SIMWOOJANG"};
        String[] names = {"정릉", "의릉", "심우장"};
        String[] personas = {"신덕왕후", "경종", "한용운"};
        for (int i = 0; i < ids.length; i++) {
            var item = items.get(i);
            assertEquals(ids[i], item.path("siteId").asString());
            assertEquals(names[i], item.path("name").asString());
            assertEquals(personas[i], item.path("persona").asString());
            assertEquals(i == 2 ? "HISTORIC_SPACE" : "ROYAL_TOMB", item.path("categoryCode").asString());
            assertEquals("PROVISIONAL", item.path("coordinateStatus").asString());
            assertTrue(item.path("lat").isNumber());
            assertTrue(item.path("lng").isNumber());
            assertTrue(item.path("story").isNull());
        }
        assertEquals(37.6026, items.get(0).path("lat").asDouble());
        assertEquals(127.0104, items.get(0).path("lng").asDouble());
        verifyNoInteractions(tokenVerifier);
    }

    @Test
    void exposesOnlyFirstStoryMetadataAndExcludesInternalContent() throws Exception {
        story("JEONGNEUNG-01", "JEONGNEUNG", 1, "도성 밖으로 옮겨진 능");
        story("INTERNAL-998", "JEONGNEUNG", 998, "내부 시험");
        story("INTERNAL-999", "UIREUNG", 999, "내부 시험");
        String json = snapshot().toString();
        assertTrue(json.contains("JEONGNEUNG-01"));
        assertTrue(json.contains("도성 밖으로 옮겨진 능"));
        assertFalse(json.contains("INTERNAL-"));
        assertFalse(json.contains("비공개 본문"));
        assertFalse(json.contains("audio_path"));
        assertFalse(json.contains("/private/"));
        assertTrue(snapshot().path("items").get(1).path("story").isNull());
    }

    @Test
    void versionTracksPublicFieldsAndIgnoresPrivateStoryChanges() throws Exception {
        String empty = snapshot().path("contentVersion").asString();
        assertEquals(empty, snapshot().path("contentVersion").asString());
        story("JEONGNEUNG-01", "JEONGNEUNG", 1, "첫 이야기");
        String first = snapshot().path("contentVersion").asString();
        assertNotEquals(empty, first);
        jdbc.update("UPDATE stories SET script = '내부 수정' WHERE story_id = 'JEONGNEUNG-01'");
        assertEquals(first, snapshot().path("contentVersion").asString());
        jdbc.update("UPDATE stories SET title = '제목 수정' WHERE story_id = 'JEONGNEUNG-01'");
        String title = snapshot().path("contentVersion").asString();
        assertNotEquals(first, title);
        jdbc.update("UPDATE sites SET coordinate_status = 'VERIFIED' WHERE site_id = 'JEONGNEUNG'");
        String verified = snapshot().path("contentVersion").asString();
        assertNotEquals(title, verified);
        assertEquals("VERIFIED", snapshot().path("items").get(0).path("coordinateStatus").asString());
        jdbc.update("UPDATE sites SET lat = lat + 0.001 WHERE site_id = 'JEONGNEUNG'");
        assertNotEquals(verified, snapshot().path("contentVersion").asString());
    }

    @Test
    void providesReviewedOperatingInfoFeesAndSourcesForAllThreeSites() throws Exception {
        for (JsonNode site : snapshot().path("items")) {
            JsonNode info = site.path("visitingInfo");
            assertEquals(site.path("siteId").asString(), info.path("siteId").asString());
            assertEquals("2026-11-20", info.path("checkedAt").asString());
            assertTrue(info.path("seasons").size() > 0);
            assertTrue(info.path("sources").path("hours").path("url").asString().startsWith("https://"));
            assertTrue(info.path("sources").path("fees").path("url").asString().startsWith("https://"));
            assertEquals(site.path("siteId").asString().equals("SIMWOOJANG") ? 0 : 1000,
                    info.path("fees").path("individualWon").asInt());
        }
        verifyNoInteractions(tokenVerifier);
    }

    @Test
    void visitingInfoChangesInvalidatePublicSnapshotVersion() throws Exception {
        String before = snapshot().path("contentVersion").asString();
        JsonNode updated = visiting.forSite("JEONGNEUNG").deepCopy();
        ((tools.jackson.databind.node.ObjectNode) updated.path("fees")).put("individualWon", 1200);
        org.mockito.Mockito.doReturn(updated).when(visiting).forSite("JEONGNEUNG");
        assertNotEquals(before, snapshot().path("contentVersion").asString());
        assertEquals(1200, snapshot().path("items").get(0).path("visitingInfo").path("fees").path("individualWon").asInt());
    }

    @Test
    void rejectsUnknownCoordinateStatus() {
        var error = assertThrows(DataAccessException.class, () ->
                jdbc.update("UPDATE sites SET coordinate_status = 'UNKNOWN' WHERE site_id = 'JEONGNEUNG'"));
        assertTrue(error.getMostSpecificCause().getMessage().contains("SQLITE_CONSTRAINT_CHECK"));
    }
}
