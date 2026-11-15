package kr.doggabi.masil.map;

import kr.doggabi.masil.site.Site;

/** Distance-only visitor map points; not verified gates or narration eligibility. */
final class SiteVisitLocation {
    final double lat, lng;
    final boolean officialGuidePoint;

    private SiteVisitLocation(double lat, double lng, boolean officialGuidePoint) {
        this.lat = lat;
        this.lng = lng;
        this.officialGuidePoint = officialGuidePoint;
    }

    static SiteVisitLocation resolve(Site site) {
        // Official Royal Palaces and Tombs Center directions, checked 2026-11-15.
        // Source URLs and limits: frontend/docs/map-visit-distance-2026-11-15.md.
        // A future verified API location always takes precedence.
        if (site.provisional()) {
            if ("JEONGNEUNG".equals(site.siteId)) {
                return new SiteVisitLocation(37.602178717850805, 127.0056565434175, true);
            }
            if ("UIREUNG".equals(site.siteId)) {
                return new SiteVisitLocation(37.603579631619034, 127.05702513975632, true);
            }
        }
        return new SiteVisitLocation(site.lat, site.lng, false);
    }
}
