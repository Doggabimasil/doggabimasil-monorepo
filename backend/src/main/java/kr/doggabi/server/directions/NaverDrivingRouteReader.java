package kr.doggabi.server.directions;

import java.util.ArrayList;
import java.util.List;

import tools.jackson.databind.JsonNode;

final class NaverDrivingRouteReader {
    private static final String DRIVING = "DRIVING";

    private NaverDrivingRouteReader() { }

    static List<KakaoRouteReader.Route> read(JsonNode response) {
        int code = response.path("code").asInt(-1);
        if (code >= 1 && code <= 4) return List.of();
        if (code != 0 || !response.path("route").path("traoptimal").isArray()) {
            throw new IllegalArgumentException("Invalid driving response");
        }
        List<KakaoRouteReader.Route> routes = new ArrayList<>();
        for (JsonNode provider : response.path("route").path("traoptimal")) {
            JsonNode summary = provider.path("summary");
            int meters = summary.path("distance").asInt(-1);
            int duration = seconds(summary.path("duration"));
            var points = readPoints(provider.path("path"));
            if (meters < 0 || duration < 0 || points.size() < 2) {
                throw new IllegalArgumentException("Invalid driving route");
            }
            var steps = readSteps(provider.path("guide"), points);
            routes.add(new KakaoRouteReader.Route(DRIVING, meters, duration, -1, steps));
        }
        return routes;
    }

    private static List<KakaoRouteReader.Point> readPoints(JsonNode path) {
        if (!path.isArray()) throw new IllegalArgumentException("Missing driving path");
        List<KakaoRouteReader.Point> points = new ArrayList<>();
        for (JsonNode pair : path) {
            double lng = pair.path(0).asDouble(Double.NaN);
            double lat = pair.path(1).asDouble(Double.NaN);
            if (!(Math.abs(lng) <= 180 && Math.abs(lat) <= 90)) {
                throw new IllegalArgumentException("Invalid driving point");
            }
            points.add(new KakaoRouteReader.Point(lat, lng));
        }
        return points;
    }

    private static List<KakaoRouteReader.Step> readSteps(JsonNode guides, List<KakaoRouteReader.Point> points) {
        List<KakaoRouteReader.Step> steps = new ArrayList<>();
        int start = 0;
        for (JsonNode guide : guides) {
            int end = guide.path("pointIndex").asInt(-1);
            String instruction = guide.path("instructions").asText("").strip();
            if (end < start || end >= points.size() || instruction.isEmpty()) continue;
            steps.add(step(instruction, points.subList(start, end + 1), seconds(guide.path("duration")), guide.path("type").asInt(-1)));
            start = end;
        }
        if (start < points.size() - 1) {
            steps.add(step("목적지까지 이동", points.subList(start, points.size()), -1, -1));
        }
        return steps;
    }

    private static KakaoRouteReader.Step step(String text, List<KakaoRouteReader.Point> points, int seconds, int maneuverType) {
        return new KakaoRouteReader.Step(DRIVING, text, List.copyOf(points), "", "", seconds, -1, List.of(), maneuverType);
    }

    private static int seconds(JsonNode duration) {
        long millis = duration.asLong(-1);
        return millis >= 0 && millis <= Integer.MAX_VALUE * 1000L
                ? (int) Math.round(millis / 1000.0) : -1;
    }
}
