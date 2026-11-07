package kr.doggabi.masil.map;

import java.util.List;
import kr.doggabi.masil.site.Site;

/** Map-only correction of legacy provisional data. Never a GPS eligibility policy. */
final class SiteMapCoordinates {
    static final class Position {
        final double lat, lng;
        Position(double lat, double lng) { this.lat = lat; this.lng = lng; }
    }

    static Position resolve(Site site, List<HeritagePoint> points) {
        if (site.provisional() && "JEONGNEUNG".equals(site.siteId)) {
            for (HeritagePoint point : points) {
                if (site.siteId.equals(point.siteId) && "JEONGNEUNG-TOMB".equals(point.id)) {
                    return new Position(point.lat, point.lng);
                }
            }
        }
        return new Position(site.lat, site.lng);
    }

    static boolean sharesRepresentativeMarker(Site site, HeritagePoint point, List<HeritagePoint> points) {
        if (!site.siteId.equals(point.siteId) || !"JEONGNEUNG-TOMB".equals(point.id)) return false;
        Position position = resolve(site, points);
        return Math.abs(position.lat - point.lat) < 0.000001
                && Math.abs(position.lng - point.lng) < 0.000001;
    }
}
