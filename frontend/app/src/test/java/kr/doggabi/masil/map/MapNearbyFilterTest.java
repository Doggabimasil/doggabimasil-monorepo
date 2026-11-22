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

public class MapNearbyFilterTest {
    private JSONObject snapshot() throws Exception {
        return new JSONObject(new String(Files.readAllBytes(Paths.get("src/debug/assets/sites-dev-v1.json")), StandardCharsets.UTF_8));
    }
    @Test public void oneKilometerIncludesNearbyButExcludesDistantSites() throws Exception {
        List<Site> sites = SiteResponse.parse(snapshot().toString(), true).items;
        MapNearbyFilter filter = new MapNearbyFilter();
        assertEquals(sites.size(), filter.filter(sites, Collections.emptyList()).size());
        Site target = sites.get(0);
        filter.setCenter(target.lat, target.lng);
        List<Site> nearby = filter.filter(sites, Collections.emptyList());
        assertEquals(1, nearby.size());
        assertTrue(nearby.contains(target));
        assertFalse(nearby.contains(sites.get(2)));
        assertFalse(nearby.contains(sites.get(1)));
        filter.clear();
        assertFalse(filter.isActive());
        assertEquals(sites.size(), filter.filter(sites, Collections.emptyList()).size());
    }
    @Test public void radiusAndCategoryApplyTogether() throws Exception {
        List<Site> sites = SiteResponse.parse(snapshot().toString(), true).items;
        MapSelection selection = new MapSelection();
        selection.nearby.setCenter(sites.get(0).lat, sites.get(0).lng);
        selection.category = 2;
        assertTrue(selection.nearby.filter(selection.filter(sites), Collections.emptyList()).isEmpty());
        SiteMapCoordinates.Position simwoojang = SiteMapCoordinates.resolve(sites.get(2), Collections.emptyList());
        selection.nearby.setCenter(simwoojang.lat, simwoojang.lng);
        assertEquals(Collections.singletonList(sites.get(2)), selection.nearby.filter(selection.filter(sites), Collections.emptyList()));
        selection.category = 1;
        assertTrue(selection.nearby.filter(selection.filter(sites), Collections.emptyList()).isEmpty());
        selection.nearby.setCenter(sites.get(0).lat, sites.get(0).lng);
        assertEquals(Collections.singletonList(sites.get(0)), selection.nearby.filter(selection.filter(sites), Collections.emptyList()));
        selection.query = "없는 장소";
        assertTrue(selection.nearby.filter(selection.filter(sites), Collections.emptyList()).isEmpty());
    }
    @Test public void boundaryUsesOneThousandMeters() throws Exception {
        JSONObject data = snapshot();
        MapNearbyFilter filter = new MapNearbyFilter();
        filter.setCenter(37.6, 127);
        double oneKmDegrees = Math.toDegrees(1000.0 / 6371000);
        data.getJSONArray("items").getJSONObject(0).put("coordinateStatus", "VERIFIED")
                .put("lat", 37.6 + oneKmDegrees * .999).put("lng", 127);
        Site inside = SiteResponse.parse(data.toString(), true).items.get(0);
        assertEquals(1, filter.filter(Collections.singletonList(inside), Collections.emptyList()).size());
        data.getJSONArray("items").getJSONObject(0).put("lat", 37.6 + oneKmDegrees * 1.001);
        Site outside = SiteResponse.parse(data.toString(), true).items.get(0);
        assertTrue(filter.filter(Collections.singletonList(outside), Collections.emptyList()).isEmpty());
        assertEquals(0, MapNearbyFilter.distanceMeters(37.6, 127, 37.6, 127), 0);
    }
    @Test public void noMatchesDoesNotMutateCatalogOrOriginalCoordinates() throws Exception {
        List<Site> sites = SiteResponse.parse(snapshot().toString(), true).items;
        double originalLat = sites.get(0).lat;
        MapNearbyFilter filter = new MapNearbyFilter();
        filter.setCenter(0, 0);
        assertTrue(filter.filter(sites, Collections.emptyList()).isEmpty());
        assertEquals(3, sites.size());
        assertEquals(originalLat, sites.get(0).lat, 0);
    }
}
