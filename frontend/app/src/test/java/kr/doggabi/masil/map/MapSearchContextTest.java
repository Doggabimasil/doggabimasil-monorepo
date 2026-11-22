package kr.doggabi.masil.map;

import static org.junit.Assert.*;
import org.junit.Test;

public class MapSearchContextTest {
    @Test public void emptyAndWhitespaceQueriesDoNotEnableAreaSearch() {
        MapSelection selection = new MapSelection();
        assertFalse(selection.hasSearchQuery());
        selection.setQuery("  \t ");
        assertFalse(selection.hasSearchQuery());
        selection.setQuery(" 정릉 ");
        assertTrue(selection.hasSearchQuery());
    }

    @Test public void clearingOrReplacingAQueryDropsItsRegionAndPendingMovement() {
        MapSelection selection = new MapSelection();
        selection.setQuery("정릉");
        selection.areaSearch.search(37.59, 127, 37.61, 127.02);
        selection.searchMovement.observe(37.6, 127, 15, .02, .02);
        selection.searchMovement.onUserMove();
        assertTrue(selection.searchMovement.observe(37.62, 127, 15, .02, .02));
        selection.areaSearch.setPending(true);
        selection.setQuery("");
        assertFalse(selection.hasSearchQuery());
        assertFalse(selection.areaSearch.isActive());
        assertFalse(selection.areaSearch.isPending());
        selection.setQuery("의릉");
        assertFalse(selection.searchMovement.observe(37.62, 127, 15, .02, .02));
        selection.searchMovement.onUserMove();
        assertTrue(selection.searchMovement.observe(37.64, 127, 15, .02, .02));
    }

    @Test public void renderingTheSameQueryPreservesTheCommittedRegion() {
        MapSelection selection = new MapSelection();
        selection.setQuery("정릉");
        selection.areaSearch.search(37.59, 127, 37.61, 127.02);
        selection.setQuery("정릉");
        assertTrue(selection.areaSearch.isActive());
    }
}
