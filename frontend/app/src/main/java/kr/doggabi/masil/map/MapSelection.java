package kr.doggabi.masil.map;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import kr.doggabi.masil.site.Site;

/** Deliberately contains no active story, playback, auth, visit or collection state. */
public final class MapSelection {
    public String query = "", candidateSiteId;
    public int category;
    public boolean listMode, searchMode, cameraFitted;
    SiteListSort listSort = SiteListSort.ACCURACY;
    SiteListSort.Center listCenter = SiteListSort.Center.MAP;
    public final MapAreaSearch areaSearch = new MapAreaSearch();
    public final MapSearchMovement searchMovement = new MapSearchMovement();
    public final MapNearbyFilter nearby = new MapNearbyFilter();
    private String pendingSiteId, pendingOrigin;
    private long pendingTicket;
    public boolean hasSearchQuery() { return !query.trim().isEmpty(); }
    public void setQuery(String next) {
        if (query.equals(next)) return;
        query = next;
        areaSearch.clear();
        searchMovement.reset();
    }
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
        return filter(sites, site -> site.name);
    }
    /**
     * shown: 화면에 보이는 장소 이름(영어·중국어 화면의 번역 이름). 검색어는 그 이름과 서버의 한국어 이름
     * 어느 쪽과 맞아도 찾는다.
     */
    public List<Site> filter(List<Site> sites, java.util.function.Function<Site, String> shown) {
        List<Site> result = new ArrayList<>();
        String needle = SiteListSort.normalize(query);
        for (Site site : sites) {
            boolean categoryMatches = category == 0 || (category == 1 && "ROYAL_TOMB".equals(site.categoryCode))
                    || (category == 2 && "HISTORIC_SPACE".equals(site.categoryCode));
            if (categoryMatches && (SiteListSort.normalize(site.name).contains(needle)
                    || SiteListSort.normalize(shown.apply(site)).contains(needle))) result.add(site);
        }
        result.sort(Comparator.comparing(shown));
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
