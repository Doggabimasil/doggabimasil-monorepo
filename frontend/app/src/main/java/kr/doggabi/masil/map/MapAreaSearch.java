package kr.doggabi.masil.map;

import java.util.ArrayList;
import java.util.List;
import kr.doggabi.masil.site.Site;

/** A committed search region stays fixed until the user explicitly searches again. */
public final class MapAreaSearch {
    private double[] bounds;
    private boolean pending;

    public void onMapMoved() { pending = true; }
    public void setPending(boolean pending) { this.pending = pending; }
    public boolean isPending() { return pending; }
    public boolean isActive() { return bounds != null; }

    public void search(double south, double west, double north, double east) {
        restore(new double[]{south, west, north, east}, false);
    }

    public void clear() { bounds = null; pending = false; }
    public double[] savedBounds() { return bounds == null ? null : bounds.clone(); }

    public void restore(double[] saved, boolean moved) {
        bounds = null;
        if (saved != null && saved.length == 4
                && Double.isFinite(saved[0]) && Double.isFinite(saved[1])
                && Double.isFinite(saved[2]) && Double.isFinite(saved[3])
                && saved[0] >= -90 && saved[2] <= 90 && saved[0] <= saved[2]
                && saved[1] >= -180 && saved[1] <= 180 && saved[3] >= -180 && saved[3] <= 180) {
            bounds = saved.clone();
        }
        pending = moved;
    }

    public List<Site> filter(List<Site> sites, List<HeritagePoint> points) {
        if (bounds == null) return new ArrayList<>(sites);
        List<Site> result = new ArrayList<>();
        for (Site site : sites) {
            SiteMapCoordinates.Position position = SiteMapCoordinates.resolve(site, points);
            boolean longitudeMatches = bounds[1] <= bounds[3]
                    ? position.lng >= bounds[1] && position.lng <= bounds[3]
                    : position.lng >= bounds[1] || position.lng <= bounds[3];
            if (position.lat >= bounds[0] && position.lat <= bounds[2] && longitudeMatches) result.add(site);
        }
        return result;
    }
}
