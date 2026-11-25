package kr.doggabi.masil.map;

import android.location.Location;

import com.naver.maps.geometry.LatLng;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import okhttp3.Call;

/** Keeps the supplied transit geometry and requests pedestrian routes for missing connections. */
final class TransitWalkingConnections {
    private final DirectionsApi directions;
    private final Consumer<Runnable> onUiThread;
    private final List<Call> requests = new ArrayList<>();
    private final Map<Integer, List<DirectionsApi.Step>> connections = new HashMap<>();
    private DirectionsApi.Route activeRoute;
    private int generation;

    TransitWalkingConnections(DirectionsApi directions, Consumer<Runnable> onUiThread) {
        this.directions = directions;
        this.onUiThread = onUiThread;
    }

    void clear() {
        generation++;
        for (Call request : requests) request.cancel();
        requests.clear();
        connections.clear();
        activeRoute = null;
    }

    void load(String siteId, DirectionsApi.Route route, LatLng origin, LatLng destination, Runnable changed) {
        if (route == activeRoute) return;
        clear();
        activeRoute = route;
        List<DirectionsApi.Step> steps = route.steps();
        for (int i = 0, transfers = 0; i < steps.size(); i++) {
            DirectionsApi.Step next = steps.get(i);
            if (!isTransit(next) || next.points().isEmpty()) continue;
            LatLng boarding = next.points().get(0);
            if (i == 0 && origin != null && separated(origin, boarding)) {
                loadConnection(siteId, origin, boarding, i, changed);
            } else if (i > 0 && transfers < 2) {
                DirectionsApi.Step previous = steps.get(i - 1);
                LatLng alighting = lastPoint(previous);
                if (isTransit(previous) && alighting != null && separated(alighting, boarding)) {
                    loadConnection(siteId, alighting, boarding, i, changed);
                    transfers++;
                }
            }
        }
        DirectionsApi.Step last = steps.get(steps.size() - 1);
        LatLng alighting = lastPoint(last);
        if (isTransit(last) && alighting != null && separated(alighting, destination)) {
            int version = generation;
            requests.add(directions.load(siteId, DirectionsMode.WALK, alighting.latitude, alighting.longitude,
                    (routes, status) -> accept(routes, status, steps.size(), version, changed)));
        }
    }

    List<DirectionsApi.Step> steps(DirectionsApi.Route route) {
        if (route != activeRoute || connections.isEmpty()) return route.steps();
        List<DirectionsApi.Step> joined = new ArrayList<>();
        for (int i = 0; i < route.steps().size(); i++) {
            joined.addAll(connections.getOrDefault(i, List.of()));
            joined.add(route.steps().get(i));
        }
        joined.addAll(connections.getOrDefault(route.steps().size(), List.of()));
        return joined;
    }

    static LatLng lastPoint(DirectionsApi.Step step) {
        List<LatLng> points = step.points();
        return points.isEmpty() ? null : points.get(points.size() - 1);
    }

    private void loadConnection(String siteId, LatLng from, LatLng to, int at, Runnable changed) {
        int version = generation;
        requests.add(directions.loadWalkingConnection(siteId, from, to,
                (routes, status) -> accept(routes, status, at, version, changed)));
    }

    private void accept(List<DirectionsApi.Route> routes, int status, int at, int version, Runnable changed) {
        if (status != 200 || routes.isEmpty()) return;
        onUiThread.accept(() -> {
            if (version != generation) return;
            connections.put(at, routes.get(0).steps());
            changed.run();
        });
    }

    private static boolean isTransit(DirectionsApi.Step step) {
        return "BUS".equals(step.type()) || "SUBWAY".equals(step.type());
    }

    private static boolean separated(LatLng a, LatLng b) {
        float[] result = new float[1];
        Location.distanceBetween(a.latitude, a.longitude, b.latitude, b.longitude, result);
        return result[0] > 12;
    }
}
