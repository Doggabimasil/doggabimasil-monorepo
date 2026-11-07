package kr.doggabi.masil.map;

import static org.junit.Assert.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.List;
import kr.doggabi.masil.site.Site;
import kr.doggabi.masil.site.SiteResponse;
import org.json.JSONObject;
import org.junit.Test;

public class SiteMapCoordinatesTest {
    private List<HeritagePoint> points() throws Exception {
        return HeritagePoint.parse(new String(Files.readAllBytes(Paths.get(
                "src/main/assets/map/jeongneung-map-points-v2.json")), StandardCharsets.UTF_8));
    }

    private JSONObject snapshot() throws Exception {
        return new JSONObject(new String(Files.readAllBytes(Paths.get(
                "src/debug/assets/sites-dev-v1.json")), StandardCharsets.UTF_8));
    }

    @Test public void oldProvisionalApiLocationIsCorrectedOnlyForMapDisplay() throws Exception {
        JSONObject data = snapshot();
        data.getJSONArray("items").getJSONObject(0).put("lat", 37.6026).put("lng", 127.0104);
        Site site = SiteResponse.parse(data.toString(), true).items.get(0);
        HeritagePoint tomb = points().stream().filter(p -> p.id.equals("JEONGNEUNG-TOMB")).findFirst().get();
        SiteMapCoordinates.Position display = SiteMapCoordinates.resolve(site, points());
        assertEquals(tomb.lat, display.lat, 0.00000001);
        assertEquals(tomb.lng, display.lng, 0.00000001);
        assertEquals(37.6026, site.lat, 0);
        assertEquals(127.0104, site.lng, 0);
        assertTrue(site.provisional());
    }

    @Test public void verifiedCoordinatesAreNotSilentlyOverridden() throws Exception {
        JSONObject data = snapshot();
        data.getJSONArray("items").getJSONObject(0).put("coordinateStatus", "VERIFIED")
                .put("lat", 37.6012).put("lng", 127.0075);
        Site site = SiteResponse.parse(data.toString(), true).items.get(0);
        SiteMapCoordinates.Position display = SiteMapCoordinates.resolve(site, points());
        assertEquals(site.lat, display.lat, 0);
        assertEquals(site.lng, display.lng, 0);
    }

    @Test public void missingMapDataAndOtherSitesKeepTheirOwnCoordinates() throws Exception {
        List<Site> sites = SiteResponse.parse(snapshot().toString(), true).items;
        SiteMapCoordinates.Position fallback = SiteMapCoordinates.resolve(sites.get(0), Collections.emptyList());
        assertEquals(sites.get(0).lat, fallback.lat, 0);
        assertEquals(sites.get(0).lng, fallback.lng, 0);
        for (Site site : sites.subList(1, sites.size())) {
            SiteMapCoordinates.Position display = SiteMapCoordinates.resolve(site, points());
            assertEquals(site.lat, display.lat, 0);
            assertEquals(site.lng, display.lng, 0);
        }
    }

    @Test public void bundledFixtureMatchesTheSourcedLocation() throws Exception {
        Site site = SiteResponse.parse(snapshot().toString(), true).items.get(0);
        HeritagePoint tomb = points().stream().filter(p -> p.id.equals("JEONGNEUNG-TOMB")).findFirst().get();
        assertEquals(tomb.lat, site.lat, 0.00000001);
        assertEquals(tomb.lng, site.lng, 0.00000001);
        assertTrue(site.provisional());
    }

    @Test public void onlyTheCoincidentTombPointSharesTheSiteMarker() throws Exception {
        List<HeritagePoint> points = points();
        Site site = SiteResponse.parse(snapshot().toString(), true).items.get(0);
        for (HeritagePoint point : points) {
            assertEquals(point.id.equals("JEONGNEUNG-TOMB"),
                    SiteMapCoordinates.sharesRepresentativeMarker(site, point, points));
        }
        JSONObject changed = snapshot();
        changed.getJSONArray("items").getJSONObject(0).put("coordinateStatus", "VERIFIED")
                .put("lat", 37.6012).put("lng", 127.0075);
        Site atEntrance = SiteResponse.parse(changed.toString(), true).items.get(0);
        HeritagePoint tomb = points.stream().filter(p -> p.id.equals("JEONGNEUNG-TOMB")).findFirst().get();
        assertFalse(SiteMapCoordinates.sharesRepresentativeMarker(atEntrance, tomb, points));
    }
}
