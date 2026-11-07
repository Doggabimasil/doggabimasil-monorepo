package kr.doggabi.masil.map;

import static org.junit.Assert.*;
import java.nio.file.Files;
import java.nio.file.Path;
import org.json.JSONObject;
import org.junit.Test;

public class HeritagePointTest {
    private JSONObject dataset() throws Exception {
        return new JSONObject(new String(Files.readAllBytes(Path.of("src/main/assets/map/jeongneung-map-points-v2.json")), java.nio.charset.StandardCharsets.UTF_8));
    }

    @Test public void bundledPointsHaveProvenanceAndDistinctIdentities() throws Exception {
        JSONObject data = dataset();
        var points = HeritagePoint.parse(data.toString());
        assertEquals(6, points.size());
        assertEquals(2, points.stream().filter(HeritagePoint::isFacility).count());
        assertTrue(points.stream().anyMatch(p -> p.name.equals("금천교")));
        assertTrue(points.stream().anyMatch(p -> p.name.equals("정자각")));
        for (int i = 0; i < data.getJSONArray("points").length(); i++) {
            JSONObject point = data.getJSONArray("points").getJSONObject(i);
            assertTrue(point.getInt("coordinateSourceVersion") > 0);
            assertFalse(point.getString("checkedAt").isEmpty());
            assertNotEquals("JEONGNEUNG-01", point.getString("pointId"));
        }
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
