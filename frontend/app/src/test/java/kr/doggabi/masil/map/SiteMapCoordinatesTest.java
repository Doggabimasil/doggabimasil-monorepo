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
                "src/main/assets/map/site-map-points-v3.json")), StandardCharsets.UTF_8));
    }

    private JSONObject snapshot() throws Exception {
        return new JSONObject(new String(Files.readAllBytes(Paths.get(
                "src/debug/assets/sites-dev-v1.json")), StandardCharsets.UTF_8));
    }

    @Test public void oldProvisionalApiLocationIsCorrectedOnlyForMapDisplay() throws Exception {
        JSONObject data = snapshot();
        data.getJSONArray("items").getJSONObject(0).put("lat", 37.6026).put("lng", 127.0104);
        Site site = SiteResponse.parse(data.toString(), true).items.get(0);
        SiteMapCoordinates.Position display = SiteMapCoordinates.resolve(site, points());
        assertEquals(37.602178717850805, display.lat, 0);
        assertEquals(127.0056565434175, display.lng, 0);
        assertEquals(SiteVisitLocation.resolve(site).lat, display.lat, 0);
        assertEquals(SiteVisitLocation.resolve(site).lng, display.lng, 0);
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

    @Test public void missingJeongneungLandmarkDataStillUsesTheOfficialGuidePoint() throws Exception {
        List<Site> sites = SiteResponse.parse(snapshot().toString(), true).items;
        SiteMapCoordinates.Position fallback = SiteMapCoordinates.resolve(sites.get(0), Collections.emptyList());
        assertEquals(37.602178717850805, fallback.lat, 0);
        assertEquals(127.0056565434175, fallback.lng, 0);

    }

    @Test public void uireungMarkerAndAreaSearchUseTheOfficialAddressPointWithoutChangingApiData() throws Exception {
        Site site = SiteResponse.parse(snapshot().toString(), true).items.stream()
                .filter(s -> "UIREUNG".equals(s.siteId)).findFirst().get();
        double oldLat = site.lat, oldLng = site.lng;
        SiteMapCoordinates.Position display = SiteMapCoordinates.resolve(site, Collections.emptyList());
        assertEquals(37.603579631619034, display.lat, 1e-10);
        assertEquals(127.05702513975632, display.lng, 1e-10);
        assertEquals(SiteVisitLocation.resolve(site).lat, display.lat, 0);
        assertEquals(SiteVisitLocation.resolve(site).lng, display.lng, 0);
        assertTrue(MapNearbyFilter.distanceMeters(oldLat, oldLng, display.lat, display.lng) > 800);
        MapAreaSearch area = new MapAreaSearch();
        area.search(display.lat - .0001, display.lng - .0001, display.lat + .0001, display.lng + .0001);
        assertEquals(Collections.singletonList(site), area.filter(Collections.singletonList(site), Collections.emptyList()));
        area.search(oldLat - .0001, oldLng - .0001, oldLat + .0001, oldLng + .0001);
        assertTrue(area.filter(Collections.singletonList(site), Collections.emptyList()).isEmpty());
        assertEquals(oldLat, site.lat, 0);
        assertEquals(oldLng, site.lng, 0);
        assertTrue(site.provisional());
    }

    @Test public void verifiedUireungApiCoordinatesTakePrecedenceOverTheLegacyCorrection() throws Exception {
        JSONObject data = snapshot();
        for (int i = 0; i < data.getJSONArray("items").length(); i++) {
            JSONObject item = data.getJSONArray("items").getJSONObject(i);
            if ("UIREUNG".equals(item.getString("siteId")))
                item.put("coordinateStatus", "VERIFIED").put("lat", 37.604).put("lng", 127.058);
        }
        Site site = SiteResponse.parse(data.toString(), true).items.stream()
                .filter(s -> "UIREUNG".equals(s.siteId)).findFirst().get();
        SiteMapCoordinates.Position display = SiteMapCoordinates.resolve(site, Collections.emptyList());
        assertEquals(site.lat, display.lat, 0);
        assertEquals(site.lng, display.lng, 0);
    }

    @Test public void simwoojangUsesItsOfficialAddressForMarkerDistanceAndAreaSearch() throws Exception {
        Site site = SiteResponse.parse(snapshot().toString(), true).items.stream()
                .filter(s -> "SIMWOOJANG".equals(s.siteId)).findFirst().get();
        double oldLat = site.lat, oldLng = site.lng;
        SiteMapCoordinates.Position display = SiteMapCoordinates.resolve(site, Collections.emptyList());
        assertEquals(37.5936232, display.lat, 1e-10);
        assertEquals(126.9916978923, display.lng, 1e-10);
        assertEquals(SiteVisitLocation.resolve(site).lat, display.lat, 0);
        assertEquals(SiteVisitLocation.resolve(site).lng, display.lng, 0);
        assertTrue(MapNearbyFilter.distanceMeters(oldLat, oldLng, display.lat, display.lng) > 1000);
        MapNearbyFilter nearby = new MapNearbyFilter();
        nearby.setCenter(display.lat, display.lng);
        assertEquals(Collections.singletonList(site), nearby.filter(Collections.singletonList(site), Collections.emptyList()));
        nearby.setCenter(oldLat, oldLng);
        assertTrue(nearby.filter(Collections.singletonList(site), Collections.emptyList()).isEmpty());
        MapAreaSearch area = new MapAreaSearch();
        area.search(display.lat - .0001, display.lng - .0001, display.lat + .0001, display.lng + .0001);
        assertEquals(Collections.singletonList(site), area.filter(Collections.singletonList(site), Collections.emptyList()));
        area.search(oldLat - .0001, oldLng - .0001, oldLat + .0001, oldLng + .0001);
        assertTrue(area.filter(Collections.singletonList(site), Collections.emptyList()).isEmpty());
        assertEquals(oldLat, site.lat, 0);
        assertEquals(oldLng, site.lng, 0);
        assertTrue(site.provisional());

        JSONObject data = snapshot();
        for (int i = 0; i < data.getJSONArray("items").length(); i++) {
            JSONObject item = data.getJSONArray("items").getJSONObject(i);
            if ("SIMWOOJANG".equals(item.getString("siteId")))
                item.put("coordinateStatus", "VERIFIED").put("lat", 37.594).put("lng", 126.992);
        }
        Site verified = SiteResponse.parse(data.toString(), true).items.stream()
                .filter(s -> "SIMWOOJANG".equals(s.siteId)).findFirst().get();
        SiteMapCoordinates.Position serverPoint = SiteMapCoordinates.resolve(verified, Collections.emptyList());
        assertEquals(verified.lat, serverPoint.lat, 0);
        assertEquals(verified.lng, serverPoint.lng, 0);
    }

    @Test public void bundledFixtureRetainsTheOriginalMappedTombLocation() throws Exception {
        Site site = SiteResponse.parse(snapshot().toString(), true).items.get(0);
        HeritagePoint tomb = points().stream().filter(p -> p.id.equals("JEONGNEUNG-TOMB")).findFirst().get();
        assertEquals(tomb.lat, site.lat, 0.00000001);
        assertEquals(tomb.lng, site.lng, 0.00000001);
        assertTrue(site.provisional());
    }

    @Test public void onlyTheNearbyTombPointSharesTheOfficialSiteMarker() throws Exception {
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
