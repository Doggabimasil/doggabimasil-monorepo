package kr.doggabi.masil.map;

import kr.doggabi.masil.site.Site;

/** Official visitor guide points for map display/distance; not verified gates or narration eligibility. */
final class SiteVisitLocation {
    final double lat, lng;
    final boolean officialGuidePoint;

    private SiteVisitLocation(double lat, double lng, boolean officialGuidePoint) {
        this.lat = lat;
        this.lng = lng;
        this.officialGuidePoint = officialGuidePoint;
    }

    static SiteVisitLocation resolve(Site site) {
        // Official Royal Palaces and Tombs Center directions / Visit Seoul destination maps.
        // Source URLs and limits: frontend/docs/map-visit-distance-2026-11-15.md.
        // A future verified API location always takes precedence.
        if (site.provisional()) {
            if ("JEONGNEUNG".equals(site.siteId)) {
                return new SiteVisitLocation(37.602178717850805, 127.0056565434175, true);
            }
            if ("UIREUNG".equals(site.siteId)) {
                return new SiteVisitLocation(37.603579631619034, 127.05702513975632, true);
            }
            // Visit Seoul KOP001399: 성북로29길 24, map coordinates rechecked 2026-11-21.
            if ("SIMWOOJANG".equals(site.siteId)) {
                return new SiteVisitLocation(37.5936232, 126.9916978923, true);
            }
        }
        return new SiteVisitLocation(site.lat, site.lng, false);
    }
}
