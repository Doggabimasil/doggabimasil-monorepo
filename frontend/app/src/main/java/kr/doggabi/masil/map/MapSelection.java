package kr.doggabi.masil.map;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.text.Normalizer;
import kr.doggabi.masil.site.Site;

/** Deliberately contains no active story, playback, auth, visit or collection state. */
public final class MapSelection {
    public String query = "", candidateSiteId;
    public int category;
    public boolean listMode, searchMode, cameraFitted;
    public final MapAreaSearch areaSearch = new MapAreaSearch();
    public final MapSearchMovement searchMovement = new MapSearchMovement();
    public final MapNearbyFilter nearby = new MapNearbyFilter();
    private String pendingSiteId, pendingOrigin;
    private long pendingTicket;
    public boolean stage(List<Site> sites, String id) {
        if (find(sites, id) == null) return false;
        pendingTicket++;
        pendingOrigin = candidateSiteId;
        pendingSiteId = id;
        return true;
    }
    public long pendingTicket() { return pendingTicket; }
    public boolean commitStaged(List<Site> sites) { return commitStaged(sites, pendingTicket); }
    /** A late save response must not apply or cancel a newer staged destination. */
    public boolean commitStaged(List<Site> sites, long expectedTicket) {
        if (expectedTicket != pendingTicket) return false;
        String next = pendingSiteId;
        boolean valid = next != null && java.util.Objects.equals(pendingOrigin, candidateSiteId)
                && find(sites, next) != null;
        cancelStaged();
        if (valid) candidateSiteId = next;
        return valid;
    }
    public void cancelStaged() { pendingTicket++; pendingSiteId = null; pendingOrigin = null; }
    public List<Site> filter(List<Site> sites) {
        List<Site> result = new ArrayList<>();
        String needle = Normalizer.normalize(query.trim(), Normalizer.Form.NFC).toLowerCase(Locale.ROOT);
        for (Site site : sites) {
            boolean categoryMatches = category == 0 || (category == 1 && "ROYAL_TOMB".equals(site.categoryCode))
                    || (category == 2 && "HISTORIC_SPACE".equals(site.categoryCode));
            if (categoryMatches && Normalizer.normalize(site.name, Normalizer.Form.NFC).toLowerCase(Locale.ROOT).contains(needle)) result.add(site);
        }
        result.sort(Comparator.comparing(site -> site.name));
        return result;
    }
    public void reconcile(List<Site> visible) {
        if (find(visible, candidateSiteId) == null) candidateSiteId = null;
    }
    public void select(List<Site> visible, String id) {
        if (find(visible, id) != null) candidateSiteId = id;
    }
    public static Site find(List<Site> sites, String id) {
        for (Site site : sites) if (site.siteId.equals(id)) return site;
        return null;
    }
}
