package kr.doggabi.masil.site;

/** Public marker metadata only: not an entrance, a visit, or a playback context. */
public final class Site {
    public final String siteId, name, categoryCode, persona, coordinateStatus;
    public final double lat, lng;
    public final SiteStory story;
    public final kr.doggabi.masil.map.SiteVisitingInfo visitingInfo;

    Site(String id, String name, double lat, double lng, String category, String persona, String status, SiteStory story) {
        this(id, name, lat, lng, category, persona, status, story, null);
    }
    Site(String id, String name, double lat, double lng, String category, String persona, String status,
         SiteStory story, kr.doggabi.masil.map.SiteVisitingInfo visitingInfo) {
        this.visitingInfo = visitingInfo;
        this.siteId = id; this.name = name; this.lat = lat; this.lng = lng;
        this.categoryCode = category; this.persona = persona; this.coordinateStatus = status; this.story = story;
    }
    public boolean provisional() { return "PROVISIONAL".equals(coordinateStatus); }
    public String categoryLabel() { return "ROYAL_TOMB".equals(categoryCode) ? "왕릉" : "역사 공간"; }
}
