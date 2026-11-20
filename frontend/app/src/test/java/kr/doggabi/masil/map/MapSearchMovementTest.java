package kr.doggabi.masil.map;

import static org.junit.Assert.*;
import org.junit.Test;

public class MapSearchMovementTest {
    @Test public void smallGesturesAccumulateAgainstOriginalViewport() {
        MapSearchMovement movement = new MapSearchMovement();
        assertFalse(movement.observe(37.6, 127, 14, .02, .02));
        movement.onUserMove();
        assertFalse(movement.observe(37.601, 127, 14, .02, .02));
        movement.onUserMove();
        assertFalse(movement.observe(37.604, 127, 14, .02, .02));
        assertFalse(movement.observe(37.606, 127, 14, .02, .02));
        assertFalse(movement.observe(37.6099, 127, 14, .02, .02));
        assertTrue(movement.observe(37.6101, 127, 14, .02, .02));
        assertFalse(movement.observe(37.6, 127, 14, .02, .02));
    }
    @Test public void slightZoomAndRotationDoNotTriggerButLargeZoomDoes() {
        MapSearchMovement movement = new MapSearchMovement();
        movement.observe(37.6, 127, 14, .02, .02);
        movement.onUserMove();
        assertFalse(movement.observe(37.6, 127, 14.2, .018, .022));
        assertTrue(movement.observe(37.6, 127, 15, .01, .01));
    }
    @Test public void automaticFocusAndCommittedSearchRebaseMovement() {
        MapSearchMovement movement = new MapSearchMovement();
        movement.observe(37.6, 127, 14, .02, .02);
        assertFalse(movement.observe(38, 128, 16, .004, .004));
        movement.onUserMove();
        assertFalse(movement.observe(38.0002, 128, 16, .004, .004));
        assertTrue(movement.observe(38.0021, 128, 16, .004, .004));
        movement.reset();
        assertFalse(movement.observe(38.002, 128, 16, .004, .004));
        movement.onUserMove();
        assertFalse(movement.observe(38.0022, 128, 16, .004, .004));
    }
}
