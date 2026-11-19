package kr.doggabi.masil.map;

import java.util.ArrayList;
import java.util.List;
import kr.doggabi.masil.site.Site;

/** Foreground-only search anchor; never a narration location or a server parameter. */
public final class MapNearbyFilter {
    public static final double RADIUS_METERS = 1000;
    private Double latitude, longitude;
    public boolean isActive() { return latitude != null; }
    public void clear() { latitude = null; longitude = null; }
    public void setCenter(double lat, double lng) {
        if (!Double.isFinite(lat) || !Double.isFinite(lng) || Math.abs(lat) > 90 || Math.abs(lng) > 180)
            throw new IllegalArgumentException("Invalid search center");
        latitude = lat; longitude = lng;
    }
    public List<Site> filter(List<Site> sites, List<HeritagePoint> points) {
        List<Site> result = new ArrayList<>();
        for (Site site : sites) {
            SiteMapCoordinates.Position position = SiteMapCoordinates.resolve(site, points);
            if (!isActive() || distanceMeters(latitude, longitude, position.lat, position.lng) <= RADIUS_METERS)
                result.add(site);
        }
        return result;
    }
    static double distanceMeters(double lat, double lng, double otherLat, double otherLng) {
        double dLat = Math.toRadians(otherLat - lat), dLng = Math.toRadians(otherLng - lng);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat)) * Math.cos(Math.toRadians(otherLat))
                * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return 6371000 * 2 * Math.asin(Math.sqrt(Math.min(1, a)));
    }
}
