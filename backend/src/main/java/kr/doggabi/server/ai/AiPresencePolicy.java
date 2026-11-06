package kr.doggabi.server.ai;

import java.time.Instant;
import tools.jackson.databind.JsonNode;
import static kr.doggabi.server.ai.AiTypes.*;

/** Reads approved observation points, never the provisional centre coordinates in sites. */
final class AiPresencePolicy {
    private final JsonNode config;
    AiPresencePolicy(JsonNode config) { this.config = config; }
    void verify(String siteId, Presence p, Instant now) {
        if (config == null || !config.path("approved").asBoolean(false))
            throw new AiException(503, "AI_PRESENCE_NOT_CONFIGURED");
        JsonNode points = config.path("sites").path(siteId);
        if (!points.isArray() || points.isEmpty()) throw new AiException(503, "AI_PRESENCE_NOT_CONFIGURED");
        if (p == null || !Double.isFinite(p.latitude()) || !Double.isFinite(p.longitude())
                || !Double.isFinite(p.accuracyMeters()) || Math.abs(p.latitude()) > 90
                || Math.abs(p.longitude()) > 180 || p.accuracyMeters() < 0 || p.measuredAt() == null
                || p.accuracyMeters() > config.path("maxAccuracyMeters").asDouble(50)
                || p.measuredAt().isBefore(now.minusSeconds(config.path("maxAgeSeconds").asLong(30)))
                || p.measuredAt().isAfter(now.plusSeconds(config.path("maxFutureSkewSeconds").asLong(5))))
            throw new AiException(403, "AI_PRESENCE_UNVERIFIED");
        for (JsonNode point : points) {
            double lat = point.path("latitude").asDouble(Double.NaN);
            double lng = point.path("longitude").asDouble(Double.NaN);
            double radius = point.path("radiusMeters").asDouble(Double.NaN);
            if (!Double.isFinite(lat) || !Double.isFinite(lng) || !Double.isFinite(radius)
                    || Math.abs(lat) > 90 || Math.abs(lng) > 180 || radius <= 0)
                throw new AiException(503, "AI_PRESENCE_NOT_CONFIGURED");
            if (distance(p.latitude(), p.longitude(), lat, lng) <= radius) return;
        }
        throw new AiException(403, "AI_NOT_ON_SITE");
    }
    static double distance(double a, double b, double c, double d) {
        double lat = Math.toRadians(c-a), lng = Math.toRadians(d-b);
        double x = Math.sin(lat/2)*Math.sin(lat/2) + Math.cos(Math.toRadians(a))
                * Math.cos(Math.toRadians(c))*Math.sin(lng/2)*Math.sin(lng/2);
        return 6371000 * 2 * Math.atan2(Math.sqrt(x), Math.sqrt(Math.max(0, 1-x)));
    }
}
