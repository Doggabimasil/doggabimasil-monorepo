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

public class MapAreaSearchTest {
    private JSONObject snapshot() throws Exception {
        return new JSONObject(new String(Files.readAllBytes(Paths.get("src/debug/assets/sites-dev-v1.json")), StandardCharsets.UTF_8));
    }

    private List<Site> sites() throws Exception { return SiteResponse.parse(snapshot().toString(), true).items; }

    @Test public void movingKeepsResultsUntilSearchIsCommitted() throws Exception {
        MapAreaSearch area = new MapAreaSearch();
        List<Site> sites = sites();
        area.onMapMoved();
        assertTrue(area.isPending());
        assertEquals(sites.size(), area.filter(sites, Collections.emptyList()).size());
        Site target = sites.get(0);
        area.search(target.lat - .0001, target.lng - .0001, target.lat + .0001, target.lng + .0001);
        assertFalse(area.isPending());
        assertEquals(Collections.singletonList(target), area.filter(sites, Collections.emptyList()));
        area.onMapMoved();
        assertEquals(Collections.singletonList(target), area.filter(sites, Collections.emptyList()));
        area.search(0, 0, 1, 1);
        assertTrue(area.filter(sites, Collections.emptyList()).isEmpty());
        assertFalse(area.isPending());
    }

    @Test public void regionIntersectsKeywordAndCategory() throws Exception {
        MapSelection selection = new MapSelection();
        List<Site> sites = sites();
        Site tomb = sites.stream().filter(s -> "ROYAL_TOMB".equals(s.categoryCode)).findFirst().get();
        selection.areaSearch.search(tomb.lat - .0001, tomb.lng - .0001, tomb.lat + .0001, tomb.lng + .0001);
        selection.query = tomb.name;
        selection.category = 1;
        assertEquals(Collections.singletonList(tomb), selection.areaSearch.filter(selection.filter(sites), Collections.emptyList()));
        selection.category = 2;
        assertTrue(selection.areaSearch.filter(selection.filter(sites), Collections.emptyList()).isEmpty());
        selection.category = 1;
        selection.query = "없는 장소";
        assertTrue(selection.areaSearch.filter(selection.filter(sites), Collections.emptyList()).isEmpty());
    }

    @Test public void usesTheDisplayedMarkerInsteadOfOldProvisionalCoordinates() throws Exception {
        JSONObject data = snapshot();
        data.getJSONArray("items").getJSONObject(0).put("lat", 37.6026).put("lng", 127.0104);
        List<Site> sites = SiteResponse.parse(data.toString(), true).items;
        List<HeritagePoint> points = HeritagePoint.parse(new String(Files.readAllBytes(Paths.get(
                "src/main/assets/map/site-map-points-v3.json")), StandardCharsets.UTF_8));
        Site target = sites.get(0);
        SiteMapCoordinates.Position marker = SiteMapCoordinates.resolve(target, points);
        MapAreaSearch area = new MapAreaSearch();
        area.search(marker.lat - .00001, marker.lng - .00001, marker.lat + .00001, marker.lng + .00001);
        assertEquals(Collections.singletonList(target), area.filter(sites, points));
        assertEquals(Collections.singletonList(target), area.filter(sites, Collections.emptyList()));
        area.search(target.lat - .00001, target.lng - .00001, target.lat + .00001, target.lng + .00001);
        assertTrue(area.filter(sites, points).isEmpty());
    }

    @Test public void restoresRegionAndPendingMovementWithoutSharingMutableArrays() throws Exception {
        MapAreaSearch original = new MapAreaSearch();
        Site target = sites().get(0);
        SiteMapCoordinates.Position marker = SiteMapCoordinates.resolve(target, Collections.emptyList());
        original.search(marker.lat, marker.lng, marker.lat, marker.lng);
        original.onMapMoved();
        double[] saved = original.savedBounds();
        MapAreaSearch restored = new MapAreaSearch();
        restored.restore(saved, original.isPending());
        saved[0] = 90;
        assertTrue(restored.isPending());
        assertEquals(1, restored.filter(sites(), Collections.emptyList()).size());
        assertArrayEquals(original.savedBounds(), restored.savedBounds(), 0);
        restored.clear();
        assertFalse(restored.isPending());
        assertFalse(restored.isActive());
        assertEquals(sites().size(), restored.filter(sites(), Collections.emptyList()).size());
    }

    @Test public void malformedSavedBoundsDoNotHidePlaces() throws Exception {
        MapAreaSearch area = new MapAreaSearch();
        for (double[] saved : new double[][]{{0, 0}, {Double.NaN, 0, 1, 1}, {40, 127, 30, 128}}) {
            area.restore(saved, false);
            assertFalse(area.isActive());
            assertEquals(sites().size(), area.filter(sites(), Collections.emptyList()).size());
        }
    }
}
