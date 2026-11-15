package kr.doggabi.masil.site;

import org.json.JSONObject;
import org.json.JSONArray;
import org.json.JSONException;
import org.junit.Test;
import org.junit.Rule;
import org.junit.rules.TemporaryFolder;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;
import kr.doggabi.masil.map.MapSelection;
import static org.junit.Assert.*;

public class SiteDataTest {
    @Test public void decomposedKoreanInputFindsTheSameSiteWithoutChangingInput() throws Exception {
        List<Site> sites = SiteResponse.parse(fixture(), true).items;
        MapSelection selection = new MapSelection();
        for (Site site : sites) {
            String typed = java.text.Normalizer.normalize(site.name, java.text.Normalizer.Form.NFD);
            selection.query = typed;
            assertEquals(site.siteId, selection.filter(sites).get(0).siteId);
            assertEquals(typed, selection.query); // Do not rewrite the IME's composing buffer.
        }
        selection.query = "없는유적지";
        assertTrue(selection.filter(sites).isEmpty());
    }
    @Test public void directionsUseSelectedDestinationAndDoNotRouteToProvisionalCoordinates() throws Exception {
        for (Site site : SiteResponse.parse(fixture(), true).items) {
            String address = "서울 " + site.name + " & 입구";
            String uri = kr.doggabi.masil.map.SiteDirections.appUri(site, address, "kr.doggabi.masil");
            assertTrue(uri.startsWith("nmap://search?query="));
            assertFalse(uri.contains("dlat="));
            assertTrue(uri.contains("%26"));
            assertTrue(uri.endsWith("&appname=kr.doggabi.masil"));
            assertFalse(kr.doggabi.masil.map.SiteDirections.webUri(address).contains(" "));
        }
        Site verified = SiteResponse.parse(fixture().replace("PROVISIONAL", "VERIFIED"), false).items.get(0);
        String route = kr.doggabi.masil.map.SiteDirections.appUri(verified, "", "kr.doggabi.masil");
        assertTrue(route.startsWith("nmap://route/public?dlat=" + verified.lat + "&dlng=" + verified.lng));
        assertFalse(route.contains("slat=")); // Never invent a departure location.
    }
    @Test public void changeCancelKeepsOriginalSelectionAndConfirmChangesOnce() throws Exception {
        List<Site> sites = SiteResponse.parse(fixture(), true).items;
        MapSelection selection = new MapSelection();
        selection.select(sites, "JEONGNEUNG");
        assertTrue(selection.stage(sites, "UIREUNG"));
        assertEquals("JEONGNEUNG", selection.candidateSiteId);
        selection.cancelStaged();
        assertFalse(selection.commitStaged(sites));
        assertEquals("JEONGNEUNG", selection.candidateSiteId);
        selection.stage(sites, "UIREUNG");
        assertTrue(selection.commitStaged(sites));
        assertEquals("UIREUNG", selection.candidateSiteId);
        assertFalse(selection.commitStaged(sites));
    }
    @Test public void pendingChangeCannotApplyAfterSourceOrDataChanges() throws Exception {
        List<Site> sites = SiteResponse.parse(fixture(), true).items;
        MapSelection selection = new MapSelection();
        selection.select(sites, "JEONGNEUNG");
        selection.stage(sites, "UIREUNG");
        selection.select(sites, "SIMWOOJANG");
        assertFalse(selection.commitStaged(sites));
        assertEquals("SIMWOOJANG", selection.candidateSiteId);
        selection.stage(sites, "UIREUNG");
        assertFalse(selection.commitStaged(Collections.emptyList()));
        assertEquals("SIMWOOJANG", selection.candidateSiteId);
    }
    @Test public void lateSaveCannotCommitOrCancelANewerDestination() throws Exception {
        List<Site> sites = SiteResponse.parse(fixture(), true).items;
        MapSelection selection = new MapSelection();
        selection.select(sites, "JEONGNEUNG");
        selection.stage(sites, "UIREUNG");
        long oldSave = selection.pendingTicket();
        selection.cancelStaged();
        selection.stage(sites, "SIMWOOJANG");
        long currentSave = selection.pendingTicket();
        assertFalse(selection.commitStaged(sites, oldSave));
        assertEquals("JEONGNEUNG", selection.candidateSiteId);
        assertTrue(selection.commitStaged(sites, currentSave));
        assertEquals("SIMWOOJANG", selection.candidateSiteId);
    }
    @Test public void cancelledSaveCannotChangeSelectionEvenToSameStagedDestination() throws Exception {
        List<Site> sites = SiteResponse.parse(fixture(), true).items;
        MapSelection selection = new MapSelection();
        selection.select(sites, "JEONGNEUNG");
        selection.stage(sites, "UIREUNG");
        long oldSave = selection.pendingTicket();
        selection.cancelStaged();
        selection.stage(sites, "UIREUNG");
        assertFalse(selection.commitStaged(sites, oldSave));
        assertEquals("JEONGNEUNG", selection.candidateSiteId);
        assertTrue(selection.commitStaged(sites, selection.pendingTicket()));
        assertEquals("UIREUNG", selection.candidateSiteId);
    }
    @Rule public TemporaryFolder temp = new TemporaryFolder();
    static String fixture() throws Exception {
        return new String(Files.readAllBytes(java.nio.file.Paths.get("src/debug/assets/sites-dev-v1.json")), StandardCharsets.UTF_8);
    }
    @Test public void parsesAllSitesAndEmptyAsDifferentValidSnapshots() throws Exception {
        assertEquals(3, SiteResponse.parse(fixture(), true).items.size());
        assertEquals(0, SiteResponse.parse("{\"schemaVersion\":1,\"contentVersion\":\"empty\",\"items\":[]}", false).items.size());
    }
    @Test public void rejectsEveryBrokenSnapshotIncludingStringCoordinatesAndDuplicateId() throws Exception {
        List<JSONObject> invalid = new ArrayList<>();
        for (Object bad : Arrays.asList(JSONObject.NULL, "37.6", 91, -91)) {
            JSONObject json = new JSONObject(fixture()); json.getJSONArray("items").getJSONObject(0).put("lat", bad); invalid.add(json);
        }
        for (String field : Arrays.asList("siteId", "categoryCode", "coordinateStatus", "name", "persona")) {
            JSONObject json = new JSONObject(fixture()); json.getJSONArray("items").getJSONObject(0).put(field, ""); invalid.add(json);
        }
        JSONObject duplicate = new JSONObject(fixture()); duplicate.getJSONArray("items").put(duplicate.getJSONArray("items").getJSONObject(0)); invalid.add(duplicate);
        JSONObject schema = new JSONObject(fixture()).put("schemaVersion", "1"); invalid.add(schema);
        JSONObject swapped = new JSONObject(fixture()); swapped.getJSONArray("items").getJSONObject(0).put("lat", 127.0104).put("lng", 37.6026); invalid.add(swapped);
        for (JSONObject json : invalid) assertThrows(JSONException.class, () -> SiteResponse.parse(json.toString(), true));
        assertThrows(JSONException.class, () -> SiteResponse.parse("<html>error</html>", true));
    }
    @Test public void unknownOptionalFieldsAreIgnoredButProvisionalIsRejectedInRelease() throws Exception {
        JSONObject json = new JSONObject(fixture()).put("futureField", true);
        assertEquals(3, SiteResponse.parse(json.toString(), true).items.size());
        assertThrows(JSONException.class, () -> SiteResponse.parse(json.toString(), false));
        String verified = json.toString().replace("PROVISIONAL", "VERIFIED");
        assertEquals(3, SiteResponse.parse(verified, false).items.size());
    }
    @Test public void filterCombinesNameAndCategoryAndKeepsSelectionAcrossListToggle() throws Exception {
        List<Site> sites = SiteResponse.parse(fixture(), true).items;
        MapSelection selection = new MapSelection(); selection.query = "릉"; selection.category = 1;
        assertEquals(2, selection.filter(sites).size());
        selection.select(selection.filter(sites), "UIREUNG"); selection.listMode = true;
        assertEquals("UIREUNG", selection.candidateSiteId);
        selection.query = "심"; assertTrue(selection.filter(sites).isEmpty());
        selection.query = ""; assertEquals(2, selection.filter(sites).size());
        selection.category = 0; assertEquals("심우장", selection.filter(sites).get(0).name);
        selection.reconcile(Collections.emptyList()); assertNull(selection.candidateSiteId);
    }
    @Test public void cacheIsScopedAtomicValidatedAndCorruptionIsNotEmptySuccess() throws Exception {
        SiteCache cache = new SiteCache(temp.getRoot(), "debug|fixture", true);
        assertNull(cache.read());
        SiteResponse response = SiteResponse.parse(fixture(), true);
        Instant time = Instant.parse("2026-11-04T00:00:00Z"); cache.write(response, time);
        assertEquals(time, cache.read().fetchedAt);
        assertEquals(3, cache.read().response.items.size());
        assertNull(new SiteCache(temp.getRoot(), "release|server", false).read());
        // Even if the scope were incorrectly reused, the release reader revalidates status.
        assertNull(new SiteCache(temp.getRoot(), "debug|fixture", false).read());
        cache.write(response, time);
        java.io.File[] files = temp.getRoot().listFiles(); assertNotNull(files); assertEquals(1, files.length);
        Files.write(files[0].toPath(), "broken".getBytes(StandardCharsets.UTF_8));
        assertNull(cache.read()); assertFalse(files[0].exists());
    }
}
