package kr.doggabi.masil.site;

import static org.junit.Assert.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.time.Instant;
import org.json.JSONObject;
import org.json.JSONArray;
import org.junit.Test;

public class SiteVisitingApiTest {
    private JSONObject payload() throws Exception {
        JSONObject catalog = new JSONObject(new String(Files.readAllBytes(Paths.get("src/debug/assets/sites-dev-v1.json")), StandardCharsets.UTF_8));
        JSONArray visiting = new JSONObject(new String(Files.readAllBytes(Paths.get("../../docs/content/site-visiting-info-v1.json")), StandardCharsets.UTF_8)).getJSONArray("items");
        for (int i = 0; i < catalog.getJSONArray("items").length(); i++) {
            JSONObject site = catalog.getJSONArray("items").getJSONObject(i);
            for (int j = 0; j < visiting.length(); j++) if (site.getString("siteId").equals(visiting.getJSONObject(j).getString("siteId")))
                site.put("visitingInfo", visiting.getJSONObject(j));
        }
        return catalog;
    }
    @Test public void serverVisitorDataSurvivesOfflineCacheRoundTrip() throws Exception {
        JSONObject json = payload();
        json.getJSONArray("items").getJSONObject(0).getJSONObject("visitingInfo").getJSONObject("fees").put("individualWon", 1200);
        SiteResponse response = SiteResponse.parse(json.toString(), true);
        assertEquals("일반 1,200원", response.items.get(0).visitingInfo.feeSummary());
        SiteCache cache = new SiteCache(Files.createTempDirectory("visiting-cache").toFile(), "server", true);
        cache.write(response, Instant.now());
        assertEquals("일반 1,200원", cache.read().response.items.get(0).visitingInfo.feeSummary());
        assertEquals("2026-11-20", response.items.get(1).visitingInfo.checkedAt);
        assertEquals("무료", response.items.get(2).visitingInfo.feeSummary());
    }
    @Test public void olderServerWithoutVisitorInfoRemainsCompatible() throws Exception {
        JSONObject json = payload();
        json.getJSONArray("items").getJSONObject(0).remove("visitingInfo");
        assertNull(SiteResponse.parse(json.toString(), true).items.get(0).visitingInfo);
    }
    @Test public void mismatchedAndMalformedVisitorInfoCannotReplaceGoodSnapshot() throws Exception {
        JSONObject json = payload();
        json.getJSONArray("items").getJSONObject(0).getJSONObject("visitingInfo").put("siteId", "UIREUNG");
        assertThrows(org.json.JSONException.class, () -> SiteResponse.parse(json.toString(), true));
        JSONObject broken = payload();
        broken.getJSONArray("items").getJSONObject(0).getJSONObject("visitingInfo").getJSONArray("seasons").getJSONObject(0).put("open", "bad-time");
        assertThrows(org.json.JSONException.class, () -> SiteResponse.parse(broken.toString(), true));
    }
}
