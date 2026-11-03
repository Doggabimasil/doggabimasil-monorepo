package kr.doggabi.masil.site;

/** Public marker metadata only: not an entrance, a visit, or a playback context. */
public final class Site {
    public final String siteId, name, categoryCode, persona, coordinateStatus;
    public final double lat, lng;

    Site(String id, String name, double lat, double lng, String category, String persona, String status) {
        this.siteId = id; this.name = name; this.lat = lat; this.lng = lng;
        this.categoryCode = category; this.persona = persona; this.coordinateStatus = status;
    }
    public boolean provisional() { return "PROVISIONAL".equals(coordinateStatus); }
    public String categoryLabel() { return "ROYAL_TOMB".equals(categoryCode) ? "왕릉" : "역사 공간"; }
}
