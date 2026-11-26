package kr.doggabi.server.directions;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NaverDrivingRouteReaderTests {
    private final JsonMapper mapper = JsonMapper.builder().build();

    @Test
    void convertsMillisecondsAndPreservesTheFullPathAcrossManeuvers() {
        var response = mapper.readTree("""
                {"code":0,"route":{"traoptimal":[
                  {"summary":{"distance":3050,"duration":382500},
                   "path":[[127.01,37.59],[127.02,37.60],[127.03,37.61]],
                   "guide":[{"pointIndex":1,"type":3,"instructions":"다음 교차로에서 우회전","duration":112000}]}
                ]}}
                """);
        var route = NaverDrivingRouteReader.read(response).get(0);
        assertEquals("DRIVING", route.type());
        assertEquals(3050, route.distanceMeters());
        assertEquals(383, route.durationSeconds());
        assertEquals(112, route.steps().get(0).durationSeconds());
        assertEquals(3, route.steps().get(0).maneuverType());
        assertEquals(-1, route.steps().get(1).maneuverType());
        var join = new KakaoRouteReader.Point(37.60, 127.02);
        assertEquals(List.of(new KakaoRouteReader.Point(37.59, 127.01), join), route.steps().get(0).points());
        assertEquals(List.of(join, new KakaoRouteReader.Point(37.61, 127.03)), route.steps().get(1).points());
    }

    @Test
    void distinguishesNoRouteFromAnInvalidResponse() {
        assertTrue(NaverDrivingRouteReader.read(mapper.readTree("{\"code\":2}")).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> NaverDrivingRouteReader.read(mapper.readTree("{\"code\":0}")));
    }
}
