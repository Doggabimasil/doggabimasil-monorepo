package kr.doggabi.masil.map;

import java.util.List;
import kr.doggabi.masil.site.Site;

/** Retained one-shot browsing destination; never an active story or a presence check. */
public final class MapFocusRequest {
    public static final String SITE_ID_KEY = "map.find.siteId";
    public static final String RESULT_KEY = "map.find.request";

    private String siteId;
    private long ticket;

    public static boolean isKnownSite(String id) {
        return "JEONGNEUNG".equals(id) || "UIREUNG".equals(id) || "SIMWOOJANG".equals(id);
    }

    public boolean request(String id) {
        if (!isKnownSite(id)) return false;
        siteId = id;
        ticket++;
        return true;
    }

    public String pendingSiteId() { return siteId; }
    public long ticket() { return ticket; }
    public Site resolve(List<Site> sites) { return MapSelection.find(sites, siteId); }

    public boolean consume(long expectedTicket) {
        if (siteId == null || ticket != expectedTicket) return false;
        cancel();
        return true;
    }

    public void cancel() { siteId = null; ticket++; }
}
