package kr.doggabi.masil.map;

import static org.junit.Assert.*;
import java.nio.file.Files;
import java.nio.file.Paths;
import kr.doggabi.masil.site.Site;
import kr.doggabi.masil.site.SiteResponse;
import org.json.JSONObject;
import org.junit.Test;

public class SiteVisitLocationTest {
    private JSONObject snapshot() throws Exception {
        return new JSONObject(new String(Files.readAllBytes(Paths.get("src/debug/assets/sites-dev-v1.json")),
                java.nio.charset.StandardCharsets.UTF_8));
    }

    @Test public void provisionalSitesUseDistinctOfficialVisitorPointsWithoutMutatingSites() throws Exception {
        for (Site site : SiteResponse.parse(snapshot().toString(), true).items) {
            SiteVisitLocation target = SiteVisitLocation.resolve(site);
            if ("JEONGNEUNG".equals(site.siteId)) {
                assertTrue(target.officialGuidePoint);
                assertEquals(37.602178717850805, target.lat, 1e-10);
                assertEquals(127.0056565434175, target.lng, 1e-10);
            } else if ("UIREUNG".equals(site.siteId)) {
                assertTrue(target.officialGuidePoint);
                assertEquals(37.603579631619034, target.lat, 1e-10);
                assertEquals(127.05702513975632, target.lng, 1e-10);
            } else {
                assertEquals("SIMWOOJANG", site.siteId);
                assertTrue(target.officialGuidePoint);
                assertEquals(37.5936232, target.lat, 1e-10);
                assertEquals(126.9916978923, target.lng, 1e-10);
            }
            assertTrue(site.provisional());
        }
    }

    @Test public void verifiedServerCoordinatesOverrideBundledGuidePoints() throws Exception {
        JSONObject data = snapshot();
        for (int i = 0; i < data.getJSONArray("items").length(); i++) {
            data.getJSONArray("items").getJSONObject(i).put("coordinateStatus", "VERIFIED")
                    .put("lat", 37.6).put("lng", 127.0);
        }
        for (Site site : SiteResponse.parse(data.toString(), true).items) {
            SiteVisitLocation target = SiteVisitLocation.resolve(site);
            assertFalse(target.officialGuidePoint);
            assertEquals(site.lat, target.lat, 0);
            assertEquals(site.lng, target.lng, 0);
        }
    }
}
