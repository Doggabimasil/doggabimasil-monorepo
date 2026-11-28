package kr.doggabi.server.directions;

import java.util.ArrayList;
import java.util.List;
import java.util.Comparator;
import java.util.LinkedHashMap;
import tools.jackson.databind.JsonNode;

final class KakaoRouteReader {
    record Point(double lat, double lng) { }
    record Vehicle(String name, String type) { }
    record Step(String type, String guidance, List<Point> points, String vehicleName, String vehicleType, int durationSeconds, int stopCount, List<String> stopNames, int maneuverType, List<Vehicle> vehicles) {
        @com.fasterxml.jackson.annotation.JsonProperty("intermediateStops")
        public List<TransitStopIndex.Stop> intermediateStops() {
            return stopNames.size() > 2 ? TransitStopIndex.intermediate(type, stopNames, points) : List.of();
        }
        Step(String type, String guidance, List<Point> points, String vehicleName, String vehicleType,
             int durationSeconds, int stopCount, List<String> stopNames, int maneuverType) {
            this(type, guidance, points, vehicleName, vehicleType, durationSeconds, stopCount, stopNames, maneuverType, List.of());
        }
    }
    record Route(String type, int distanceMeters, int durationSeconds, int transfers, List<Step> steps, List<String> labels) {
        Route(String type, int distanceMeters, int durationSeconds, int transfers, List<Step> steps) {
            this(type, distanceMeters, durationSeconds, transfers, steps, List.of());
        }
        Route labeled(List<String> labels) {
            return new Route(type, distanceMeters, durationSeconds, transfers, steps, labels);
        }
    }

    private KakaoRouteReader() { }

    static List<Route> read(JsonNode response, boolean transit) {
        if (transit) {
            String status = response.path("status").asText("");
            if (List.of("NO_RESULTS", "EQUAL_POINTS", "STARTNODES_NULL", "ENDNODES_NULL").contains(status)) {
                return List.of();
            }
            if (!"OK".equals(status) || !response.path("routes").isArray()) throw invalid();
            record Candidate(Route route, int walkingMeters) { }
            List<Candidate> candidates = new ArrayList<>();
            for (JsonNode entry : response.path("routes")) {
                Route route = readRoute(entry, true);
                int walking = route.distanceMeters();
                for (JsonNode step : entry.path("steps")) {
                    var props = step.path("properties");
                    if (!"WALKING".equals(props.path("type").asText())) walking -= props.path("distance").asInt(0);
                }
                candidates.add(new Candidate(route, Math.max(0, walking)));
            }
            if (candidates.isEmpty()) return List.of();
            var fastest = Comparator.comparingInt((Candidate c) -> c.route().durationSeconds());
            var recommended = new LinkedHashMap<List<List<?>>, Route>();
            var winners = List.of(candidates.stream().min(fastest).orElseThrow(),
                    candidates.stream().min(Comparator.comparingInt(Candidate::walkingMeters).thenComparing(fastest)).orElseThrow(),
                    candidates.get(0));
            var labels = List.of("FASTEST", "LEAST_WALK", "OPTIMAL");
            for (int i = 0; i < winners.size(); i++) {
                Route route = winners.get(i).route();
                List<List<?>> rides = new ArrayList<>();
                for (Step step : route.steps()) {
                    if (!"WALKING".equals(step.type())) rides.add(List.of(step.type(), step.vehicleName(), step.vehicles(),
                            step.stopNames().isEmpty() ? List.of(step.guidance(), step.points()) : step.stopNames()));
                }
                Route existing = recommended.getOrDefault(rides, route);
                var tags = new ArrayList<>(existing.labels());
                tags.add(labels.get(i));
                recommended.put(rides, existing.labeled(tags));
            }
            return List.copyOf(recommended.values());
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
            JsonNode providerVehicles = properties.path("vehicles");
            JsonNode vehicle = providerVehicles.path(0);
            List<Vehicle> vehicles = new ArrayList<>();
            if ("BUS".equals(type)) {
                for (JsonNode candidate : providerVehicles) {
                    String name = candidate.path("name").asText("").strip();
                    if (!name.isEmpty()) vehicles.add(new Vehicle(name, candidate.path("type").asText("").strip()));
                }
            }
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
                    properties.path("time").asInt(-1), stopCount, stopNames, -1, List.copyOf(vehicles)));
        }
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("Invalid route provider response");
    }
}
