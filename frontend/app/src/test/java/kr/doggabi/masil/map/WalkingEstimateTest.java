package kr.doggabi.masil.map;

import static org.junit.Assert.*;
import org.junit.Test;

public class WalkingEstimateTest {
    @Test public void roundsUpUsingDisclosedEightyMetersPerMinute() {
        assertEquals(0, WalkingEstimate.minutes(0));
        assertEquals(1, WalkingEstimate.minutes(1));
        assertEquals(1, WalkingEstimate.minutes(80));
        assertEquals(2, WalkingEstimate.minutes(81));
        assertEquals(3, WalkingEstimate.minutes(195));
        assertEquals(13, WalkingEstimate.minutes(1000));
    }
    @Test public void invalidDistancesCannotBecomeValidWalkingTimes() {
        assertThrows(IllegalArgumentException.class, () -> WalkingEstimate.minutes(-1));
        assertThrows(IllegalArgumentException.class, () -> WalkingEstimate.minutes(Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> WalkingEstimate.minutes(Double.POSITIVE_INFINITY));
    }
}
