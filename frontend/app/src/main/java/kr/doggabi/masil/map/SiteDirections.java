package kr.doggabi.masil.map;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import kr.doggabi.masil.site.Site;

/** Provisional map points are not verified entrances; search the address until reviewed. */
public final class SiteDirections {
    private SiteDirections() { }
    public static String appUri(Site site, String address, String packageName) {
        return appUri(site.provisional(), site.lat, site.lng, site.name, address, packageName, DirectionsMode.TRANSIT);
    }
    static String appUri(boolean provisional, double lat, double lng, String name, String address,
                         String packageName, DirectionsMode mode) {
        String action = provisional ? "search?query=" + encode(address)
                : "route/" + mode.naverRoute + "?dlat=" + lat + "&dlng=" + lng + "&dname=" + encode(name);
        return "nmap://" + action + "&appname=" + encode(packageName);
    }
    public static String webUri(String address) { return "https://map.naver.com/p/search/" + encode(address); }
    private static String encode(String value) {
        try { return URLEncoder.encode(value, StandardCharsets.UTF_8.name()).replace("+", "%20"); }
        catch (java.io.UnsupportedEncodingException impossible) { throw new AssertionError(impossible); }
    }
}
