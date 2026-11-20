package kr.doggabi.masil.site;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Validates the complete snapshot before it can reach the UI or replace the cache. */
public final class SiteResponse {
    public final String contentVersion;
    public final List<Site> items;
    public final String json;
    private SiteResponse(String version, List<Site> items, String json) {
        this.contentVersion = version;
        this.items = Collections.unmodifiableList(items);
        this.json = json;
    }
    public static SiteResponse parse(String json, boolean allowProvisional) throws JSONException {
        JSONObject root = new JSONObject(json);
        Object schema = root.get("schemaVersion");
        if (!(schema instanceof Integer) || (Integer) schema != 1) throw invalid("schemaVersion");
        String version = string(root, "contentVersion");
        JSONArray rows = root.getJSONArray("items");
        List<Site> sites = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.getJSONObject(i);
            String id = string(row, "siteId");
            if (!java.util.Arrays.asList("JEONGNEUNG", "UIREUNG", "SIMWOOJANG").contains(id) || !ids.add(id)) throw invalid("siteId");
            String category = string(row, "categoryCode");
            if (!java.util.Arrays.asList("ROYAL_TOMB", "HISTORIC_SPACE").contains(category)) throw invalid("categoryCode");
            String status = string(row, "coordinateStatus");
            if (!java.util.Arrays.asList("VERIFIED", "PROVISIONAL").contains(status)
                    || (!allowProvisional && !"VERIFIED".equals(status))) throw invalid("coordinateStatus");
            SiteStory story = null;
            if (row.has("story") && !row.isNull("story")) {
                JSONObject metadata = row.getJSONObject("story");
                story = new SiteStory(string(metadata, "storyId"), string(metadata, "title"));
            }
            kr.doggabi.masil.map.SiteVisitingInfo visiting = null;
            if (row.has("visitingInfo") && !row.isNull("visitingInfo")) {
                try { visiting = kr.doggabi.masil.map.SiteVisitingInfo.parseItem(row.getJSONObject("visitingInfo")); }
                catch (RuntimeException e) { throw invalid("visitingInfo"); }
                if (!id.equals(visiting.siteId) || !string(row, "name").equals(visiting.name)) throw invalid("visitingInfo.siteId");
            }
            sites.add(new Site(id, string(row, "name"), number(row, "lat", 90),
                    number(row, "lng", 180), category, string(row, "persona"), status, story, visiting));
        }
        return new SiteResponse(version, sites, json);
    }
    private static String string(JSONObject row, String key) throws JSONException {
        Object value = row.get(key);
        if (!(value instanceof String) || ((String) value).trim().isEmpty()) throw invalid(key);
        return ((String) value).trim();
    }
    private static double number(JSONObject row, String key, double limit) throws JSONException {
        Object value = row.get(key);
        if (!(value instanceof Number)) throw invalid(key);
        double result = ((Number) value).doubleValue();
        if (!Double.isFinite(result) || Math.abs(result) > limit) throw invalid(key);
        return result;
    }
    private static JSONException invalid(String field) { return new JSONException("Invalid site field: " + field); }
}
