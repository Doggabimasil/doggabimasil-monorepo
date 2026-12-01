package kr.doggabi.server.directions;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class DirectionsAddressTests {
    private final JsonMapper mapper = JsonMapper.builder().build();

    @Test
    void geocodingInterpretsStringCoordinatesAndSkipsIncompleteMatches() {
        var matches = DirectionsController.readAddresses(mapper.readTree("""
                {"documents":[
                  {"address_name":"서울특별시 중구 예시로 10","x":"126.9784","y":"37.5663"},
                  {"address_name":"좌표 누락","x":"126.5"},
                  {"address_name":"범위 초과","x":"240","y":"37.5"}
                ]}
                """));
        assertEquals(1, matches.size());
        assertEquals(37.5663, matches.get(0).lat());
        assertEquals(126.9784, matches.get(0).lng());
    }

    @Test
    void returnsNoMatchesForUnrecognizedAddress() {
        assertTrue(DirectionsController.readAddresses(mapper.readTree("{\"documents\":[]}")).isEmpty());
    }

    @Test
    void placeResultsKeepThePlaceNameAndShowTheAddressSeparately() {
        var matches = DirectionsController.readOrigins(mapper.readTree("""
                {"documents":[
                  {"place_name":"성신여대입구역 1번출구","address_name":"서울 성북구 동선동",
                   "road_address_name":"","x":"127.017","y":"37.592"}
                ]}
                """), true);
        assertEquals("성신여대입구역 1번출구", matches.get(0).address());
        assertEquals("서울 성북구 동선동", matches.get(0).detail());
    }

    @Test
    void subwayExitSearchRequiresTheMatchingStationAndExit() {
        String search = "성신여대입구역 4호선 1번출구";
        assertTrue(DirectionsController.matchesExit("성신여대입구역 1번 출구", search));
        assertFalse(DirectionsController.matchesExit("성신여대입구역", search));
        assertFalse(DirectionsController.matchesExit("성신여대입구역 11번 출구", search));
        assertFalse(DirectionsController.matchesExit("한성대입구역 1번 출구", search));
        assertFalse(DirectionsController.matchesExit("성신여대입구역 2호선 1번 출구", search));
    }

    @Test
    void abbreviatedUniversityBeatsNearbyFacilitiesAndPreservesOtherProviderResults() {
        var entrance = new DirectionsController.AddressMatch("국민대학교 정문", "", 37.5926, 127.0172);
        var cafe = new DirectionsController.AddressMatch("카페 국민대점", "", 37.5926, 127.0173);
        var university = new DirectionsController.AddressMatch("국민대학교", "", 37.611, 126.997);
        var origin = new DirectionsController.Coordinates(37.5926, 127.0173);

        assertEquals(List.of(university, entrance, cafe),
                DirectionsController.relevantFirst(List.of(entrance, cafe, university), "국민대", origin));
    }

    @Test
    void exactPlaceNamesUseDistanceToBreakTiesAndRankBeforeUniversityAliases() {
        var campus = new DirectionsController.AddressMatch("국민대학교 서울캠퍼스", "", 37.610, 126.997);
        var nearer = new DirectionsController.AddressMatch("국민대", "", 37.5927, 127.017);
        var farther = new DirectionsController.AddressMatch("국민대", "", 37.545, 126.922);
        var origin = new DirectionsController.Coordinates(37.5926, 127.0173);

        assertEquals(List.of(nearer, farther, campus),
                DirectionsController.relevantFirst(List.of(campus, farther, nearer), "국민대", origin));
    }

    @Test
    void placeSearchRecoversNearestSameNameFromDistanceResultsAndDeduplicates() {
        var controller = new DirectionsController(null, mapper, "test-key", "", "");
        var kakao = RestClient.builder().baseUrl("https://dapi.kakao.com");
        var upstream = MockRestServiceServer.bindTo(kakao).build();
        ReflectionTestUtils.setField(controller, "kakao", kakao.build());

        upstream.expect(queryParam("sort", "accuracy")).andExpect(queryParam("size", "15"))
                .andRespond(withSuccess("""
                        {"documents":[
                          {"place_name":"예시카페","address_name":"서울 중구","x":"126.978","y":"37.566"},
                          {"place_name":"예시카페 베이커리","address_name":"서울 성북구","x":"127.017","y":"37.592"}
                        ]}
                        """, MediaType.APPLICATION_JSON));
        upstream.expect(queryParam("sort", "distance"))
                .andExpect(queryParam("x", "127.0173")).andExpect(queryParam("y", "37.5926"))
                .andRespond(withSuccess("""
                        {"documents":[
                          {"place_name":"예시카페","address_name":"서울 성북구","x":"127.0172","y":"37.5927"},
                          {"place_name":"예시카페 베이커리","address_name":"서울 성북구","x":"127.017","y":"37.592"}
                        ]}
                        """, MediaType.APPLICATION_JSON));

        var response = controller.searchAddresses(
                new DirectionsController.AddressQuery("예시카페", 37.5926, 127.0173));
        assertEquals(List.of(
                new DirectionsController.AddressMatch("예시카페", "서울 성북구", 37.5927, 127.0172),
                new DirectionsController.AddressMatch("예시카페", "서울 중구", 37.566, 126.978),
                new DirectionsController.AddressMatch("예시카페 베이커리", "서울 성북구", 37.592, 127.017)
        ), response.getBody().matches());
        upstream.verify();
    }

    @Test
    void placeSearchKeepsRelevantResultsWhenDistanceLookupFails() {
        var controller = new DirectionsController(null, mapper, "test-key", "", "");
        var kakao = RestClient.builder().baseUrl("https://dapi.kakao.com");
        var upstream = MockRestServiceServer.bindTo(kakao).build();
        ReflectionTestUtils.setField(controller, "kakao", kakao.build());

        upstream.expect(queryParam("sort", "accuracy")).andRespond(withSuccess("""
                {"documents":[{"place_name":"예시카페","address_name":"서울 중구","x":"126.978","y":"37.566"}]}
                """, MediaType.APPLICATION_JSON));
        upstream.expect(queryParam("sort", "distance"))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));

        var response = controller.searchAddresses(
                new DirectionsController.AddressQuery("예시카페", 37.5926, 127.0173));
        assertEquals(List.of(new DirectionsController.AddressMatch("예시카페", "서울 중구", 37.566, 126.978)),
                response.getBody().matches());
        upstream.verify();
    }

    @Test
    void optionalOriginSortsMatchingPlacesByGeographicDistance() {
        var far = new DirectionsController.AddressMatch("먼 지점", "", 37.546, 126.922);
        var nearby = new DirectionsController.AddressMatch("가까운 지점", "", 37.5927, 127.017);
        var results = List.of(far, nearby);
        var origin = new DirectionsController.Coordinates(37.5926, 127.0173);
        assertEquals(List.of(nearby, far), DirectionsController.nearestFirst(results, origin));
        assertEquals(results, DirectionsController.nearestFirst(results, null));
    }
}
