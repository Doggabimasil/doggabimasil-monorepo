package kr.doggabi.server.directions;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class KakaoRouteReaderTests {
    private final JsonMapper mapper = JsonMapper.builder().build();

    @Test
    void walkingPreservesGeometryAndConvertsLongitudeFirstCoordinates() {
        var routes = KakaoRouteReader.read(mapper.readTree("""
                {"route":{"properties":{"totalDistance":125,"totalTime":103},"legs":[{"steps":[
                  {"properties":{"guidance":"횡단보도 건너기"},"path":{"points":[[127.01,37.60],[127.02,37.61]]}}
                ]}]}}
                """), false);

        var route = routes.get(0);
        assertEquals(103, route.durationSeconds());
        assertEquals(125, route.distanceMeters());
        assertEquals("횡단보도 건너기", route.steps().get(0).guidance());
        assertEquals(new KakaoRouteReader.Point(37.60, 127.01), route.steps().get(0).points().get(0));
    }

    @Test
    void transitMergesTheThreeLabelsForTheSameWinningRide() {
        String route = """
                {"properties":{"type":"%s","totalDistance":400,"totalTime":300,"transfers":1},
                 "steps":[{"properties":{"type":"%s","guidance":"테스트 정류장에서 승차","time":144,
                   "stops":[{"name":"출발"},{"name":"경유"},{"name":"도착"}],
                   "vehicles":[{"name":"102","type":"간선"},{"name":"1022","type":"지선"},
                       {"name":"성북22","type":"마을"},{"name":"272","type":"간선"},{"name":"9401","type":"광역"}]}},
                   {"properties":{"type":"WALKING","time":68,"stops":[{"name":"하차"},{"name":"도착"}]}}]}
                """;
        var routes = KakaoRouteReader.read(mapper.readTree("""
                {"status":"OK","routes":[%s,%s,%s,%s]}
                """.formatted(route.formatted("BUS", "BUS"), route.formatted("BUS", "BUS"),
                route.formatted("SUBWAY", "SUBWAY"), route.formatted("BUS_AND_SUBWAY", "SUBWAY"))), true);

        assertEquals(List.of("BUS"),
                routes.stream().map(KakaoRouteReader.Route::type).toList());
        assertEquals(1, routes.get(0).transfers());
        assertEquals(List.of("FASTEST", "LEAST_WALK", "OPTIMAL"), routes.get(0).labels());
        var firstBus = routes.get(0).steps().get(0);
        assertEquals("102", firstBus.vehicleName());
        assertEquals("간선", firstBus.vehicleType());
        assertEquals(List.of("102", "1022", "성북22", "272", "9401"),
                firstBus.vehicles().stream().map(KakaoRouteReader.Vehicle::name).toList());
        assertEquals(List.of("간선", "지선", "마을", "간선", "광역"),
                firstBus.vehicles().stream().map(KakaoRouteReader.Vehicle::type).toList());
        assertEquals(144, firstBus.durationSeconds());
        assertEquals(2, firstBus.stopCount());
        assertEquals(List.of("출발", "경유", "도착"), firstBus.stopNames());
        assertEquals(-1, routes.get(0).steps().get(1).stopCount());
        assertTrue(routes.get(0).steps().get(0).points().isEmpty());
    }

    @Test
    void ranksAllTransitCandidatesIncludingWalkingOmittedFromSteps() {
        String template = """
                {"properties":{"type":"BUS","totalDistance":1000,"totalTime":%d},
                 "steps":[{"properties":{"type":"BUS","distance":%d,"vehicles":[{"name":"%s"}]}}]}
                """;
        String routes = String.join(",", template.formatted(600, 600, "A"), template.formatted(530, 500, "B"),
                template.formatted(520, 450, "C"), template.formatted(450, 300, "D"), template.formatted(650, 990, "E"));
        var results = KakaoRouteReader.read(mapper.readTree("{\"status\":\"OK\",\"routes\":[" + routes + "]}"), true);
        assertEquals(List.of("D", "E", "A"), results.stream().map(r -> r.steps().get(0).vehicleName()).toList());
        assertEquals(List.of(List.of("FASTEST"), List.of("LEAST_WALK"), List.of("OPTIMAL")),
                results.stream().map(KakaoRouteReader.Route::labels).toList());
    }

    @Test
    void noRouteAndInvalidProviderStatusAreDifferent() {
        assertTrue(KakaoRouteReader.read(mapper.readTree("{\"status\":\"NO_RESULTS\"}"), true).isEmpty());
        assertThrows(IllegalArgumentException.class,
                () -> KakaoRouteReader.read(mapper.readTree("{\"status\":\"INVALID_REQUEST\"}"), true));
    }
}
