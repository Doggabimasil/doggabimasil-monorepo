package kr.doggabi.masil.map;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;

public class DrivingManeuverTest {
    @Test
    public void usesTheProviderTypeAndKeepsRoundaboutsDistinct() {
        assertEquals(DrivingManeuver.RIGHT, DrivingManeuver.from(step(3, "교차로 안내")));
        assertEquals(DrivingManeuver.ROUNDABOUT, DrivingManeuver.from(step(104, "6시 방향")));
        assertEquals(DrivingManeuver.U_TURN, DrivingManeuver.from(step(6, "교차로 안내")));
    }

    @Test
    public void readsActionsFromAnOlderServerWithoutConfusingRoadNames() {
        assertEquals(DrivingManeuver.LEFT, DrivingManeuver.from(step(-1, "왼쪽 11시 방향")));
        assertEquals(DrivingManeuver.RIGHT, DrivingManeuver.from(step(-1, "'좌회전길' 방면으로 우회전")));
        assertEquals(DrivingManeuver.ARRIVAL, DrivingManeuver.from(step(-1, "목적지")));
        assertEquals(DrivingManeuver.UNKNOWN, DrivingManeuver.from(step(-1, "'직진길' 방면으로 진입")));
    }

    private static DirectionsApi.Step step(int type, String instruction) {
        return new DirectionsApi.Step("DRIVING", instruction, List.of(), "", "", -1, -1, List.of(), type);
    }
}
