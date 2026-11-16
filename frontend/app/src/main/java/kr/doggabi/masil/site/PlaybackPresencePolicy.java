package kr.doggabi.masil.site;

import java.time.Instant;
import org.json.JSONArray;
import org.json.JSONObject;

/** Offline playback boundary. Generated from the same reviewed file supplied to the server. */
public final class PlaybackPresencePolicy {
    private final JSONObject policy;
    public PlaybackPresencePolicy(String json) throws org.json.JSONException { policy = new JSONObject(json); }

    public PresenceGate.Verdict check(String site, Presence fix, long now) {
        try {
            if (!policy.getBoolean("approved") || fix == null || site == null) return PresenceGate.Verdict.UNVERIFIED;
            long measured = Instant.parse(fix.measuredAt).toEpochMilli();
            double maxAccuracy = policy.getDouble("maxAccuracyMeters");
            long maxAge = policy.getLong("maxAgeSeconds"), future = policy.getLong("maxFutureSkewSeconds");
            if (!Double.isFinite(maxAccuracy) || maxAccuracy <= 0 || maxAge <= 0 || future < 0
                    || !Double.isFinite(fix.latitude) || Math.abs(fix.latitude) > 90
                    || !Double.isFinite(fix.longitude) || Math.abs(fix.longitude) > 180
                    || !Double.isFinite(fix.accuracyMeters) || fix.accuracyMeters < 0 || fix.accuracyMeters > maxAccuracy
                    || measured < now - maxAge * 1000 || measured > now + future * 1000) return PresenceGate.Verdict.UNVERIFIED;
            JSONArray circles = policy.getJSONObject("sites").getJSONArray(site);
            if (circles.length() == 0) return PresenceGate.Verdict.UNVERIFIED;
            boolean inside = false;
            for (int i = 0; i < circles.length(); i++) {
                JSONObject c = circles.getJSONObject(i);
                double lat = c.getDouble("latitude"), lng = c.getDouble("longitude"), radius = c.getDouble("radiusMeters");
                if (!Double.isFinite(lat) || Math.abs(lat)>90 || !Double.isFinite(lng) || Math.abs(lng)>180
                        || !Double.isFinite(radius) || radius<=0) return PresenceGate.Verdict.UNVERIFIED;
                double dLat=Math.toRadians(lat-fix.latitude), dLng=Math.toRadians(lng-fix.longitude);
                double h=Math.sin(dLat/2)*Math.sin(dLat/2) + Math.cos(Math.toRadians(fix.latitude))
                        *Math.cos(Math.toRadians(lat))*Math.sin(dLng/2)*Math.sin(dLng/2);
                double distance=12742000*Math.atan2(Math.sqrt(h),Math.sqrt(Math.max(0,1-h)));
                inside |= distance<=radius;
            }
            return inside ? PresenceGate.Verdict.ON_SITE : PresenceGate.Verdict.OFF_SITE;
        } catch (Exception invalid) { return PresenceGate.Verdict.UNVERIFIED; }
    }
}
