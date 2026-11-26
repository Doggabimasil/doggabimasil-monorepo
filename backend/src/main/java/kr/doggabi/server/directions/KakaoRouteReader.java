package kr.doggabi.server.directions;

import java.util.ArrayList;
import java.util.List;
import java.util.HashSet;
import java.util.Set;
import tools.jackson.databind.JsonNode;

final class KakaoRouteReader {
    record Point(double lat, double lng) { }
    record Step(String type, String guidance, List<Point> points, String vehicleName, String vehicleType, int durationSeconds, int stopCount, List<String> stopNames, int maneuverType) {
        Step(String type, String guidance, List<Point> points, String vehicleName, String vehicleType,
             int durationSeconds, int stopCount, List<String> stopNames) {
            this(type, guidance, points, vehicleName, vehicleType, durationSeconds, stopCount, stopNames, -1);
        }
    }
    record Route(String type, int distanceMeters, int durationSeconds, int transfers, List<Step> steps) { }

    private KakaoRouteReader() { }

    static List<Route> read(JsonNode response, boolean transit) {
        if (transit) {
            String status = response.path("status").asText("");
            if (List.of("NO_RESULTS", "EQUAL_POINTS", "STARTNODES_NULL", "ENDNODES_NULL").contains(status)) {
                return List.of();
            }
            if (!"OK".equals(status) || !response.path("routes").isArray()) throw invalid();
            List<Route> preferred = new ArrayList<>();
            List<Route> sameMode = new ArrayList<>();
            Set<String> includedTypes = new HashSet<>();
            for (JsonNode entry : response.path("routes")) {
                Route route = readRoute(entry, true);
                if (includedTypes.add(route.type())) preferred.add(route);
                else if (sameMode.size() < 2) sameMode.add(route);
                if (preferred.size() == 3) return preferred;
            }
            for (Route route : sameMode) {
                if (preferred.size() == 3) break;
                preferred.add(route);
            }
            return preferred;
        }
        JsonNode route = response.path("route");
        if (route.isNull() || route.isMissingNode()) {
            if (response.has("route") || "NO_RESULTS".equals(response.path("status").asText(""))) return List.of();
            throw invalid();
        }
        return List.of(readRoute(route, false));
    }

    private static Route readRoute(JsonNode node, boolean transit) {
        JsonNode summary = node.path("properties");
        List<Step> steps = new ArrayList<>();
        if (transit) {
            readSteps(node.path("steps"), true, steps);
        } else {
            for (JsonNode leg : node.path("legs")) readSteps(leg.path("steps"), false, steps);
        }
        if (steps.isEmpty()) throw invalid();
        int distance = summary.path("totalDistance").asInt(-1);
        int duration = summary.path("totalTime").asInt(-1);
        if (distance < 0 || duration < 0) throw invalid();
        return new Route(transit ? summary.path("type").asText("") : "WALKING", distance, duration,
                transit ? summary.path("transfers").asInt(-1) : -1, steps);
    }

    private static void readSteps(JsonNode nodes, boolean transit, List<Step> steps) {
        for (JsonNode node : nodes) {
            JsonNode properties = node.path("properties");
            List<Point> points = new ArrayList<>();
            for (JsonNode xy : node.path("path").path("points")) {
                double lng = xy.path(0).asDouble(Double.NaN);
                double lat = xy.path(1).asDouble(Double.NaN);
                if (!(Math.abs(lng) <= 180 && Math.abs(lat) <= 90)) throw invalid();
                points.add(new Point(lat, lng));
            }
            String type = transit ? properties.path("type").asText("") : "WALKING";
            JsonNode vehicle = properties.path("vehicles").path(0);
            JsonNode stops = properties.path("stops");
            boolean ridesTransit = "BUS".equals(type) || "SUBWAY".equals(type);
            List<String> stopNames = new ArrayList<>();
            if (ridesTransit && stops.isArray()) {
                for (JsonNode stop : stops) stopNames.add(stop.path("name").asText("").strip());
            }
            int stopCount = stopNames.size() >= 2 ? stopNames.size() - 1 : -1;
            steps.add(new Step(type,
                    properties.path("guidance").asText(""), points,
                    vehicle.path("name").asText(""), vehicle.path("type").asText(""),
                    properties.path("time").asInt(-1), stopCount, stopNames));
        }
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("Invalid route provider response");
    }
}
