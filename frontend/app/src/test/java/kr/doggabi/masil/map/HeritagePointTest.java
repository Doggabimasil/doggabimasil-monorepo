package kr.doggabi.masil.map;

import static org.junit.Assert.*;
import java.nio.file.Files;
import java.nio.file.Path;
import org.json.JSONObject;
import org.junit.Test;

public class HeritagePointTest {
    private JSONObject naverDataset() throws Exception {
        return new JSONObject(new String(Files.readAllBytes(Path.of("src/main/assets/map/uireung-naver-points-v1.json")), java.nio.charset.StandardCharsets.UTF_8));
    }

    @Test public void uireungTicketAndTwoTombsUseDistinctNaverPlaceReferences() throws Exception {
        var data = naverDataset();
        var points = HeritagePoint.parse(data.toString());
        assertEquals(3, points.size());
        assertEquals(1, points.stream().filter(HeritagePoint::isFacility).count());
        double[][] expected = {{37.604439, 127.0586822}, {37.6033804, 127.0567108}, {37.6035424, 127.0571463}};
        String[] names = {"매표소", "경종왕릉", "선의왕후릉"};
        java.util.Set<String> ids = new java.util.HashSet<>();
        for (HeritagePoint point : HeritagePoint.parse(dataset().toString())) {
            assertNotEquals("UIREUNG-FORMER-AUDITORIUM", point.id);
            ids.add(point.id);
        }
        for (int i = 0; i < points.size(); i++) {
            HeritagePoint point = points.get(i);
            assertEquals("UIREUNG", point.siteId);
            assertEquals(names[i], point.name);
            assertEquals(expected[i][0], point.lat, 0);
            assertEquals(expected[i][1], point.lng, 0);
            assertTrue(ids.add(point.id));
            assertEquals("서울 성북구 화랑로32길 146-35", data.getJSONArray("points").getJSONObject(i).getString("address"));
        }
        assertEquals(15, ids.size());
        assertTrue(MapNearbyFilter.distanceMeters(points.get(1).lat, points.get(1).lng,
                points.get(2).lat, points.get(2).lng) > 30);
    }

    @Test public void sourceReferencesCannotBeMislabeledAsOsmLicensedData() throws Exception {
        JSONObject naver = naverDataset();
        naver.put("license", "ODbL-1.0");
        assertThrows(IllegalArgumentException.class, () -> HeritagePoint.parse(naver.toString()));
        JSONObject osm = dataset();
        osm.put("license", "SOURCE_REFERENCE");
        assertThrows(IllegalArgumentException.class, () -> HeritagePoint.parse(osm.toString()));
    }

    private JSONObject dataset() throws Exception {
        return new JSONObject(new String(Files.readAllBytes(Path.of("src/main/assets/map/site-map-points-v3.json")), java.nio.charset.StandardCharsets.UTF_8));
    }

    @Test public void bundledPointsHaveProvenanceAndDistinctIdentities() throws Exception {
        JSONObject data = dataset();
        var points = HeritagePoint.parse(data.toString());
        assertEquals(12, points.size());
        assertEquals(5, points.stream().filter(HeritagePoint::isFacility).count());
        assertEquals(6, points.stream().filter(p -> p.siteId.equals("JEONGNEUNG")).count());
        assertEquals(4, points.stream().filter(p -> p.siteId.equals("UIREUNG")).count());
        assertEquals(2, points.stream().filter(p -> p.siteId.equals("SIMWOOJANG")).count());
        assertTrue(points.stream().anyMatch(p -> p.name.equals("금천교")));
        assertTrue(points.stream().anyMatch(p -> p.name.equals("정자각")));
        for (int i = 0; i < data.getJSONArray("points").length(); i++) {
            JSONObject point = data.getJSONArray("points").getJSONObject(i);
            assertTrue(point.getInt("coordinateSourceVersion") > 0);
            assertFalse(point.getString("checkedAt").isEmpty());
            assertNotEquals("JEONGNEUNG-01", point.getString("pointId"));
        }
    }

    @Test public void nearbySimwoojangFacilitiesAreNotSoldAsInternalOrTicketedAttractions() throws Exception {
        var points = HeritagePoint.parse(dataset().toString());
        for (HeritagePoint point : points) {
            if (!point.siteId.equals("SIMWOOJANG")) continue;
            assertTrue(point.description.contains("내부가 아닌"));
            assertNotEquals("TICKET_OFFICE", point.kind);
            assertTrue(point.isFacility());
        }
        assertTrue(points.stream().anyMatch(p -> p.siteId.equals("UIREUNG") && p.name.equals("정자각")));
        assertTrue(points.stream().anyMatch(p -> p.siteId.equals("UIREUNG") && p.kind.equals("TOILET")));
    }

    @Test public void relabelingAnotherSitesPointDoesNotBypassItsGeographicBounds() throws Exception {
        JSONObject data = dataset();
        data.getJSONArray("points").getJSONObject(0)
                .put("siteId", "SIMWOOJANG").put("pointId", "SIMWOOJANG-INVALID");
        assertThrows(IllegalArgumentException.class, () -> HeritagePoint.parse(data.toString()));
    }

    @Test public void invalidCoordinatesCannotBePublished() throws Exception {
        JSONObject data = dataset();
        data.getJSONArray("points").getJSONObject(0).put("lat", 0);
        assertThrows(IllegalArgumentException.class, () -> HeritagePoint.parse(data.toString()));
    }

    @Test public void anotherSitesPointsCannotLeakIntoJeongneung() throws Exception {
        JSONObject data = dataset();
        data.getJSONArray("points").getJSONObject(0).put("siteId", "UIREUNG");
        assertThrows(IllegalArgumentException.class, () -> HeritagePoint.parse(data.toString()));
    }

    @Test public void missingLicenseAndDuplicateIdsAreRejected() throws Exception {
        JSONObject data = dataset();
        data.put("license", "unknown");
        assertThrows(IllegalArgumentException.class, () -> HeritagePoint.parse(data.toString()));
        JSONObject duplicate = dataset();
        duplicate.getJSONArray("points").put(duplicate.getJSONArray("points").getJSONObject(0));
        assertThrows(IllegalArgumentException.class, () -> HeritagePoint.parse(duplicate.toString()));
    }

    @Test public void facilitiesNeedTheirOwnSourceAndSupportedCategory() throws Exception {
        JSONObject data = dataset();
        JSONObject facility = data.getJSONArray("points").getJSONObject(4);
        facility.put("descriptionSourceUrl", "https://example.com/unsupported");
        assertThrows(IllegalArgumentException.class, () -> HeritagePoint.parse(data.toString()));
        JSONObject unknown = dataset();
        unknown.getJSONArray("points").getJSONObject(4).put("kind", "SHOP");
        assertThrows(IllegalArgumentException.class, () -> HeritagePoint.parse(unknown.toString()));
    }
}
