package kr.doggabi.masil.location;
import org.junit.Test;
import static org.junit.Assert.*;
public class MapLocationFixTest {
    @Test public void acceptsRecentPreciseAndApproximateFixes() {
        assertTrue(MapLocationFix.usable(37.6, 127.0, 10, 1000));
        assertTrue(MapLocationFix.usable(37.6, 127.0, 3000, 0));
    }
    @Test public void rejectsStaleFutureAndUnknownAccuracyInsteadOfShowingZeroDistance() {
        assertFalse(MapLocationFix.usable(37.6, 127.0, 10, 120000));
        assertFalse(MapLocationFix.usable(37.6, 127.0, 10, -1));
        assertFalse(MapLocationFix.usable(37.6, 127.0, Float.NaN, 0));
        assertFalse(MapLocationFix.usable(37.6, 127.0, 0, 0));
        assertFalse(MapLocationFix.usable(37.6, 127.0, 5001, 0));
    }
    @Test public void rejectsInvalidCoordinates() {
        assertFalse(MapLocationFix.usable(Double.NaN, 127, 10, 0));
        assertFalse(MapLocationFix.usable(127, 37, 10, 0));
        assertFalse(MapLocationFix.usable(37, Double.POSITIVE_INFINITY, 10, 0));
    }
}
