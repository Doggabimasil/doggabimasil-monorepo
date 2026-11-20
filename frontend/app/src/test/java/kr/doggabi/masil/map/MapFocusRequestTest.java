package kr.doggabi.masil.map;

import static org.junit.Assert.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import kr.doggabi.masil.site.Site;
import kr.doggabi.masil.site.SiteResponse;
import org.junit.Test;

public class MapFocusRequestTest {
    private List<Site> sites() throws Exception {
        return SiteResponse.parse(new String(Files.readAllBytes(Paths.get(
                "src/debug/assets/sites-dev-v1.json")), StandardCharsets.UTF_8), true).items;
    }

    @Test public void allCollectionDestinationsResolveFromRealSiteData() throws Exception {
        MapFocusRequest request = new MapFocusRequest();
        for (String id : Arrays.asList("JEONGNEUNG", "UIREUNG", "SIMWOOJANG")) {
            assertTrue(request.request(id));
            assertEquals(id, request.resolve(sites()).siteId);
        }
    }

    @Test public void waitsForDataWithoutLosingTheDestination() throws Exception {
        MapFocusRequest request = new MapFocusRequest();
        request.request("UIREUNG");
        assertNull(request.resolve(Collections.emptyList()));
        assertEquals("UIREUNG", request.pendingSiteId());
        assertEquals("UIREUNG", request.resolve(sites()).siteId);
    }

    @Test public void completedRequestCannotReplayOnRotationOrRefresh() throws Exception {
        MapFocusRequest request = new MapFocusRequest();
        request.request("SIMWOOJANG");
        long ticket = request.ticket();
        assertTrue(request.consume(ticket));
        assertFalse(request.consume(ticket));
        assertNull(request.pendingSiteId());
        assertNull(request.resolve(sites()));
    }

    @Test public void newerDestinationRejectsAnOlderScheduledMove() throws Exception {
        MapFocusRequest request = new MapFocusRequest();
        request.request("JEONGNEUNG");
        long older = request.ticket();
        request.request("UIREUNG");
        assertFalse(request.consume(older));
        assertEquals("UIREUNG", request.resolve(sites()).siteId);
        assertTrue(request.consume(request.ticket()));
    }

    @Test public void userInteractionCancelsLateMoves() {
        MapFocusRequest request = new MapFocusRequest();
        request.request("JEONGNEUNG");
        long ticket = request.ticket();
        request.cancel();
        assertFalse(request.consume(ticket));
        assertNull(request.pendingSiteId());
    }

    @Test public void previewWaitsForDataAndAppliesOnlyOnceWhileCameraRequestIsPending() throws Exception {
        MapFocusRequest request = new MapFocusRequest();
        request.requestPreview("JEONGNEUNG");
        assertNull(request.takePreviewSite(Collections.emptyList()));
        assertTrue(request.hasPendingPreview());
        assertEquals("JEONGNEUNG", request.takePreviewSite(sites()).siteId);
        assertNull(request.takePreviewSite(sites()));
        assertEquals("JEONGNEUNG", request.resolve(sites()).siteId);
    }

    @Test public void newerSelectionCannotReapplyAnOlderPreview() throws Exception {
        MapFocusRequest request = new MapFocusRequest();
        request.requestPreview("JEONGNEUNG");
        request.cancel();
        request.request("UIREUNG");
        assertFalse(request.hasPendingPreview());
        assertNull(request.takePreviewSite(sites()));
        assertEquals("UIREUNG", request.resolve(sites()).siteId);
    }

    @Test public void unknownOrMissingDestinationsDoNotReplaceAValidRequest() {
        MapFocusRequest request = new MapFocusRequest();
        request.request("JEONGNEUNG");
        long ticket = request.ticket();
        assertFalse(request.request(null));
        assertFalse(request.request("UNKNOWN"));
        assertEquals(ticket, request.ticket());
        assertEquals("JEONGNEUNG", request.pendingSiteId());
    }
}
