package kr.doggabi.masil.map;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

/** Display-only landmarks. Never used for presence checks or as a story/session ID. */
final class HeritagePoint {
    final String id, siteId, name, kind, description, coordinateSourceUrl, descriptionSourceUrl;
    final double lat, lng;

    private HeritagePoint(JSONObject point) throws org.json.JSONException {
        id = point.getString("pointId");
        siteId = point.getString("siteId");
        name = point.getString("name");
        kind = point.getString("kind");
        description = point.getString("description");
        lat = point.getDouble("lat");
        lng = point.getDouble("lng");
        coordinateSourceUrl = point.getString("coordinateSourceUrl");
        descriptionSourceUrl = point.getString("descriptionSourceUrl");
        if (!"JEONGNEUNG".equals(siteId) || id.trim().isEmpty() || name.trim().isEmpty()
                || !Double.isFinite(lat) || !Double.isFinite(lng)
                || lat < 37.599 || lat > 37.604 || lng < 127.002 || lng > 127.009
                || !"MAPPED_NOT_FIELD_VERIFIED".equals(point.getString("coordinateStatus"))
                || !coordinateSourceUrl.matches("https://www\\.openstreetmap\\.org/(node|way)/[0-9]+")
                || !("LANDMARK".equals(kind) || "TICKET_OFFICE".equals(kind) || "TOILET".equals(kind))
                || !("LANDMARK".equals(kind)
                    ? "https://mediahub.seoul.go.kr/archives/1278554".equals(descriptionSourceUrl)
                    : coordinateSourceUrl.equals(descriptionSourceUrl))) {
            throw new IllegalArgumentException("Invalid heritage display point");
        }
    }

    boolean isFacility() { return !"LANDMARK".equals(kind); }

    static List<HeritagePoint> parse(String json) throws org.json.JSONException {
        JSONObject root = new JSONObject(json);
        if (!"ODbL-1.0".equals(root.getString("license"))) {
            throw new IllegalArgumentException("Missing map data license");
        }
        JSONArray rows = root.getJSONArray("points");
        List<HeritagePoint> result = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        for (int i = 0; i < rows.length(); i++) {
            HeritagePoint point = new HeritagePoint(rows.getJSONObject(i));
            if (!ids.add(point.id)) throw new IllegalArgumentException("Duplicate heritage point");
            result.add(point);
        }
        return Collections.unmodifiableList(result);
    }
}
