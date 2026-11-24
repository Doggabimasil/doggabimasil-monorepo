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

    private HeritagePoint(JSONObject point, String license) throws org.json.JSONException {
        id = point.getString("pointId");
        siteId = point.getString("siteId");
        name = point.getString("name");
        kind = point.getString("kind");
        description = point.getString("description");
        lat = point.getDouble("lat");
        lng = point.getDouble("lng");
        coordinateSourceUrl = point.getString("coordinateSourceUrl");
        descriptionSourceUrl = point.getString("descriptionSourceUrl");
        if (!id.startsWith(siteId + "-") || name.trim().isEmpty()
                || !Double.isFinite(lat) || !Double.isFinite(lng)
                || !withinSiteBounds(siteId, lat, lng)
                || !"MAPPED_NOT_FIELD_VERIFIED".equals(point.getString("coordinateStatus"))
                || !("ODbL-1.0".equals(license)
                    ? coordinateSourceUrl.matches("https://www\\.openstreetmap\\.org/(node|way)/[0-9]+")
                    : "UIREUNG".equals(siteId)
                        && coordinateSourceUrl.matches("https://pcmap\\.place\\.naver\\.com/place/[0-9]+/home")
                        && "NAVER_PLACE_ROUTE_DESTINATION".equals(point.getString("coordinateMethod")))
                || !("LANDMARK".equals(kind) || "TICKET_OFFICE".equals(kind) || "TOILET".equals(kind) || "REST_AREA".equals(kind))
                || !("LANDMARK".equals(kind)
                    ? (coordinateSourceUrl.equals(descriptionSourceUrl)
                        || "https://mediahub.seoul.go.kr/archives/1278554".equals(descriptionSourceUrl)
                        || "https://mediahub.seoul.go.kr/archives/2008830".equals(descriptionSourceUrl))
                    : coordinateSourceUrl.equals(descriptionSourceUrl))) {
            throw new IllegalArgumentException("Invalid heritage display point");
        }
    }

    private static boolean withinSiteBounds(String site, double lat, double lng) {
        if ("JEONGNEUNG".equals(site)) return lat >= 37.599 && lat <= 37.604 && lng >= 127.002 && lng <= 127.009;
        if ("UIREUNG".equals(site)) return lat >= 37.600 && lat <= 37.608 && lng >= 127.052 && lng <= 127.062;
        if ("SIMWOOJANG".equals(site)) return lat >= 37.590 && lat <= 37.596 && lng >= 126.988 && lng <= 126.995;
        return false;
    }

    boolean isFacility() { return !"LANDMARK".equals(kind); }

    private HeritagePoint(HeritagePoint base, String name, String description) {
        id = base.id; siteId = base.siteId; kind = base.kind; lat = base.lat; lng = base.lng;
        coordinateSourceUrl = base.coordinateSourceUrl; descriptionSourceUrl = base.descriptionSourceUrl;
        this.name = name; this.description = description;
    }

    /** 화면 언어의 이름·설명으로 바꾼 목록. translated는 {points: {pointId: {name, description}}}이며 없는 지점은 그대로 둔다. */
    static List<HeritagePoint> translated(List<HeritagePoint> points, JSONObject translated) {
        JSONObject texts = translated == null ? null : translated.optJSONObject("points");
        if (texts == null) return points;
        List<HeritagePoint> result = new ArrayList<>();
        for (HeritagePoint point : points) {
            JSONObject text = texts.optJSONObject(point.id);
            result.add(text == null ? point : new HeritagePoint(point,
                    text.optString("name", point.name), text.optString("description", point.description)));
        }
        return Collections.unmodifiableList(result);
    }

    static List<HeritagePoint> parse(String json) throws org.json.JSONException {
        JSONObject root = new JSONObject(json);
        String license = root.getString("license");
        if (!"ODbL-1.0".equals(license) && !"SOURCE_REFERENCE".equals(license)) {
            throw new IllegalArgumentException("Missing map data license");
        }
        JSONArray rows = root.getJSONArray("points");
        List<HeritagePoint> result = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        for (int i = 0; i < rows.length(); i++) {
            HeritagePoint point = new HeritagePoint(rows.getJSONObject(i), license);
            if (!ids.add(point.id)) throw new IllegalArgumentException("Duplicate heritage point");
            result.add(point);
        }
        return Collections.unmodifiableList(result);
    }
}
