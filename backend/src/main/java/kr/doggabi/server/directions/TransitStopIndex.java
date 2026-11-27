package kr.doggabi.server.directions;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import kr.doggabi.server.directions.KakaoRouteReader.Point;

/** Matches the operator's ordered stop names to nearby points on the vehicle's path. */
final class TransitStopIndex {
    record Stop(String name, double lat, double lng) { }
    private static final Map<String, List<Point>> STOPS = load();

    private static String key(String type, String name) {
        String clean = name.replaceAll("\\([^)]*\\)|[^가-힣a-zA-Z0-9]", "");
        if ("SUBWAY".equals(type)) clean = clean.replaceFirst("역$", "");
        return type + clean;
    }

    private static Map<String, List<Point>> load() {
        Map<String, List<Point>> index = new HashMap<>();
        try (var input = TransitStopIndex.class.getResourceAsStream("/directions/seoul-stops.tsv");
             var reader = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8))) {
            for (String line; (line = reader.readLine()) != null;) {
                if (line.startsWith("#")) continue;
                String[] fields = line.split("\\t");
                var position = new Point(Double.parseDouble(fields[2]), Double.parseDouble(fields[3]));
                index.computeIfAbsent(key(fields[0], fields[1]), ignored -> new ArrayList<>()).add(position);
            }
        } catch (IOException e) {
            throw new IllegalStateException("Unable to read transit stops", e);
        }
        return index;
    }

    static List<Stop> intermediate(String type, List<String> names, List<Point> path) {
        List<Stop> result = new ArrayList<>();
        if (path.size() < 2) return result;
        double previous = 0;
        for (int i = 1; i + 1 < names.size(); i++) {
            String name = names.get(i);
            var stations = STOPS.get(key(type, name));
            if (stations == null) continue;
            double limit = "BUS".equals(type) ? 55 : 180;
            double best = limit * limit;
            double progress = previous;
            Stop match = null;
            for (Point station : stations) {
                for (int j = (int) previous; j + 1 < path.size(); j++) {
                    Point a = path.get(j), b = path.get(j + 1);
                    double dx = (b.lng() - a.lng()) * 88000, dy = (b.lat() - a.lat()) * 111000;
                    double x = (station.lng() - a.lng()) * 88000, y = (station.lat() - a.lat()) * 111000;
                    double length = dx * dx + dy * dy;
                    if (length == 0) continue;
                    double t = Math.max(0, Math.min(1, (x * dx + y * dy) / length));
                    double error = Math.pow(x - t * dx, 2) + Math.pow(y - t * dy, 2);
                    if (j + t <= previous || error >= best) continue;
                    best = error;
                    progress = j + t;
                    match = new Stop(name, a.lat() + t * (b.lat() - a.lat()), a.lng() + t * (b.lng() - a.lng()));
                }
            }
            if (match != null) {
                result.add(match);
                previous = progress;
            }
        }
        return result;
    }
}
