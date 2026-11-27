package kr.doggabi.masil.map;

import com.naver.maps.geometry.LatLng;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;

public class GuidanceProgressTest {
    @Test
    public void advancesAfterTwoFixesBeyondTheBoardingPoint() {
        GuidanceProgress progress = new GuidanceProgress();
        List<GuidanceProgress.Stage> route = List.of(
                stage("WALKING", 37.59, 37.591),
                stage("BUS", 37.591, 37.594),
                stage("WALKING", 37.594, 37.595));

        assertEquals(0, progress.update(route, null, point(37.5905), 5, 1_000_000_000));
        assertEquals(0, progress.update(route, null, point(37.591), 5, 2_000_000_000));
        assertEquals(0, progress.update(route, null, point(37.592), 5, 3_000_000_000L));
        assertEquals(1, progress.update(route, null, point(37.5921), 5, 4_000_000_000L));
        assertEquals(1, progress.update(route, null, point(37.5905), 5, 5_000_000_000L));
        assertEquals(1, progress.update(route, null, point(37.5945), 80, 6_000_000_000L));
        assertEquals(1, progress.update(route, null, point(37.5945), 5, 7_000_000_000L));
        assertEquals(2, progress.update(route, null, point(37.5946), 5, 8_000_000_000L));
    }

    @Test
    public void recognizesTheOriginWhenTheWalkingPathWasSnapped() {
        GuidanceProgress progress = new GuidanceProgress();
        assertEquals(0, progress.update(List.of(stage("WALKING", 37.5903, 37.591)),
                point(37.59), point(37.59), 5, 1_000_000_000L));
    }

    @Test
    public void remainingTimeFollowsDistanceAndIgnoresOffRouteFixes() {
        GuidanceProgress progress = new GuidanceProgress();
        var route = List.of(stage("WALKING", 37.590, 37.592));

        assertEquals(120, progress.remainingSeconds(route, 120));
        progress.update(route, null, point(37.591), 5, 1_000_000_000L);
        assertEquals(60, progress.remainingSeconds(route, 120), 1);
        progress.update(route, null, point(37.598), 5, 2_000_000_000L);
        assertEquals(60, progress.remainingSeconds(route, 120), 1);
        progress.update(route, null, point(37.592), 5, 3_000_000_000L);
        assertEquals(0, progress.remainingSeconds(route, 120));
    }

    private static GuidanceProgress.Stage stage(String type, double start, double end) {
        var step = new DirectionsApi.Step(type, "", List.of(point(start), point(end)), "", "", 60, -1, List.of(), -1);
        return new GuidanceProgress.Stage(new RouteDetailsSheet.Segment(type, "", 60, -1, List.of()), List.of(step));
    }

    private static LatLng point(double latitude) {
        return new LatLng(latitude, 127.01);
    }
}
