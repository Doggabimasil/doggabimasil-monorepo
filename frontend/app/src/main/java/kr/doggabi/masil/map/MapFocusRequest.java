package kr.doggabi.masil.map;

import java.util.List;
import kr.doggabi.masil.site.Site;

/** Retained one-shot browsing destination; never an active story or a presence check. */
public final class MapFocusRequest {
    public static final String SITE_ID_KEY = "map.find.siteId";
    public static final String RESULT_KEY = "map.find.request";

    private String siteId;
    private long ticket;
    private boolean previewPending;

    public static boolean isKnownSite(String id) {
        return "JEONGNEUNG".equals(id) || "UIREUNG".equals(id) || "SIMWOOJANG".equals(id);
    }

    public boolean request(String id) {
        if (!isKnownSite(id)) return false;
        siteId = id;
        previewPending = false;
        ticket++;
        return true;
    }

    public void requestPreview(String id) {
        if (request(id)) previewPending = true;
    }

    public boolean hasPendingPreview() { return previewPending; }

    public Site takePreviewSite(List<Site> sites) {
        if (!previewPending) return null;
        Site site = resolve(sites);
        if (site != null) previewPending = false;
        return site;
    }

    public String pendingSiteId() { return siteId; }
    public long ticket() { return ticket; }
    public Site resolve(List<Site> sites) { return MapSelection.find(sites, siteId); }

    public boolean consume(long expectedTicket) {
        if (siteId == null || ticket != expectedTicket) return false;
        cancel();
        return true;
    }

    public void cancel() {
        siteId = null;
        previewPending = false;
        ticket++;
    }
}
