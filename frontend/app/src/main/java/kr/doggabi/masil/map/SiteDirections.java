package kr.doggabi.masil.map;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import kr.doggabi.masil.site.Site;

/** Provisional map points are not verified entrances; search the address until reviewed. */
public final class SiteDirections {
    private SiteDirections() { }
    public static String appUri(Site site, String address, String packageName) {
        String action = site.provisional() ? "search?query=" + encode(address)
                : "route/public?dlat=" + site.lat + "&dlng=" + site.lng + "&dname=" + encode(site.name);
        return "nmap://" + action + "&appname=" + encode(packageName);
    }
    public static String webUri(String address) { return "https://map.naver.com/p/search/" + encode(address); }
    private static String encode(String value) {
        try { return URLEncoder.encode(value, StandardCharsets.UTF_8.name()).replace("+", "%20"); }
        catch (java.io.UnsupportedEncodingException impossible) { throw new AssertionError(impossible); }
    }
}
