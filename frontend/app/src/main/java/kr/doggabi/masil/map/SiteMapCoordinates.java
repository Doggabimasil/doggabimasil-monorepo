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
        if (site.provisional() && ("JEONGNEUNG".equals(site.siteId)
                || "UIREUNG".equals(site.siteId) || "SIMWOOJANG".equals(site.siteId))) {
            // Official address guide points shared by marker, area search, nearby filter and distance.
            // Rechecked 2026-11-21: Royal Palaces and Tombs Center / Visit Seoul KOP001399.
            SiteVisitLocation guide = SiteVisitLocation.resolve(site);
            return new Position(guide.lat, guide.lng);
        }
        return new Position(site.lat, site.lng);
    }

    static boolean sharesRepresentativeMarker(Site site, HeritagePoint point, List<HeritagePoint> points) {
        if (!site.siteId.equals(point.siteId) || !"JEONGNEUNG-TOMB".equals(point.id)) return false;
        Position position = resolve(site, points);
        // The official guide point and mapped tomb differ by 5.3m: show one representative.
        return MapNearbyFilter.distanceMeters(position.lat, position.lng, point.lat, point.lng) <= 10;
    }
}
