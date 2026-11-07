package kr.doggabi.masil.map;

import static org.junit.Assert.*;
import java.nio.file.Files;
import java.nio.file.Path;
import org.json.JSONObject;
import org.junit.Test;

public class HeritagePointTest {
    private JSONObject dataset() throws Exception {
        return new JSONObject(new String(Files.readAllBytes(Path.of("src/main/assets/map/jeongneung-viewpoints-v1.json")), java.nio.charset.StandardCharsets.UTF_8));
    }

    @Test public void bundledPointsHaveProvenanceAndDistinctIdentities() throws Exception {
        JSONObject data = dataset();
        var points = HeritagePoint.parse(data.toString());
        assertEquals(4, points.size());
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
}
