package kr.doggabi.masil.map;

import com.naver.maps.geometry.LatLng;

import java.util.List;

/** Matches a foreground GPS fix to the ordered stages of the chosen route. */
final class GuidanceProgress {
    private static final double METERS_PER_DEGREE = 111_195;
    private static final double OVERLAP_MARGIN_METERS = 7;
    private static final long CONFIRMATION_INTERVAL_NANOS = 500_000_000L;

    private record Projection(double distance, double along, double length) { }

    record Stage(RouteDetailsSheet.Segment details, List<DirectionsApi.Step> steps) { }

    private int current = -1;
    private int pending = -1;
    private long pendingAt;
    private double stageFraction;

    int current() { return current; }

    void reset(int stage) {
        if (current != stage || stage < 0) stageFraction = 0;
        current = stage;
        pending = -1;
    }

    int update(List<Stage> stages, LatLng origin, LatLng position, float accuracy, long sampleTime) {
        if (!Float.isFinite(accuracy) || accuracy <= 0 || accuracy > 65) return current;
        double longitudeScale = METERS_PER_DEGREE * Math.cos(Math.toRadians(position.latitude));
        double maxDistance = Math.max(18, Math.min(55, accuracy * 1.5));
        int best = -1;
        double bestDistance = maxDistance;
        for (int index = 0; index < stages.size(); index++) {
            double distance = project(stages.get(index), position, longitudeScale).distance();
            // When two segments overlap, prefer the earlier one until the fix clearly leaves it.
            if (distance <= maxDistance && (best < 0 || distance + OVERLAP_MARGIN_METERS < bestDistance)) {
                best = index;
                bestDistance = distance;
            }
        }
        // The walking provider can snap the start of the first segment away from the requested origin.
        if (best < 0 && current < 0 && origin != null && !stages.isEmpty()
                && "WALKING".equals(stages.get(0).details().type())) {
            double dx = (origin.longitude - position.longitude) * longitudeScale;
            double dy = (origin.latitude - position.latitude) * METERS_PER_DEGREE;
            if (Math.hypot(dx, dy) <= maxDistance) best = 0;
        }
        if (best <= current) {
            pending = -1;
        } else if (current < 0 || (best == pending && sampleTime - pendingAt >= CONFIRMATION_INTERVAL_NANOS)) {
            current = best;
            stageFraction = 0;
            pending = -1;
        } else if (best != pending) {
            pending = best;
            pendingAt = sampleTime;
        }
        if (current >= 0) {
            Projection match = project(stages.get(current), position, longitudeScale);
            if (match.distance() <= maxDistance && match.length() > 0) {
                stageFraction = Math.max(stageFraction, match.along() / match.length());
            }
        }
        return current;
    }

    int remainingSeconds(List<Stage> stages, int totalSeconds) {
        if (current < 0 || stages.isEmpty()) return totalSeconds;
        double totalWeight = 0;
        double completedWeight = 0;
        for (int index = 0; index < stages.size(); index++) {
            double weight = 0;
            for (DirectionsApi.Step step : stages.get(index).steps()) {
                if (step.durationSeconds() >= 0) {
                    weight += step.durationSeconds();
                } else {
                    double speed = switch (step.type()) {
                        case "SUBWAY" -> 11;
                        case "BUS", "DRIVING" -> 7;
                        default -> 1.3;
                    };
                    for (int point = 1; point < step.points().size(); point++) {
                        weight += step.points().get(point - 1).distanceTo(step.points().get(point)) / speed;
                    }
                }
            }
            totalWeight += weight;
            if (index < current) completedWeight += weight;
            else if (index == current) completedWeight += weight * stageFraction;
        }
        if (totalWeight == 0) return totalSeconds;
        return (int) Math.ceil(totalSeconds * Math.max(0, 1 - completedWeight / totalWeight));
    }

    private static Projection project(Stage stage, LatLng fix, double longitudeScale) {
        double length = 0;
        double along = 0;
        double nearestSquared = Double.POSITIVE_INFINITY;
        for (DirectionsApi.Step step : stage.steps()) {
            double previousX = 0;
            double previousY = 0;
            boolean first = true;
            for (LatLng point : step.points()) {
                double x = (point.longitude - fix.longitude) * longitudeScale;
                double y = (point.latitude - fix.latitude) * METERS_PER_DEGREE;
                double fraction = 0;
                double dx = x - previousX;
                double dy = y - previousY;
                double lengthSquared = dx * dx + dy * dy;
                if (!first && lengthSquared > 0) {
                    fraction = Math.max(0, Math.min(1, -(previousX * dx + previousY * dy) / lengthSquared));
                }
                double nearestX = first ? x : previousX + fraction * dx;
                double nearestY = first ? y : previousY + fraction * dy;
                double distanceSquared = nearestX * nearestX + nearestY * nearestY;
                double segmentLength = first ? 0 : Math.sqrt(lengthSquared);
                if (distanceSquared < nearestSquared) {
                    nearestSquared = distanceSquared;
                    along = length + fraction * segmentLength;
                }
                length += segmentLength;
                previousX = x;
                previousY = y;
                first = false;
            }
        }
        return new Projection(Math.sqrt(nearestSquared), along, length);
    }
}
