package kr.doggabi.masil.map;

/** Accumulates small gestures against one reference viewport, not the previous gesture. */
public final class MapSearchMovement {
    private double[] reference;
    private boolean userMoved;
    public void onUserMove() { userMoved = true; }
    public void reset() { reference = null; userMoved = false; }

    public boolean observe(double lat, double lng, double zoom, double latSpan, double lngSpan) {
        if (reference == null || !userMoved) {
            reference = new double[]{lat, lng, zoom, Math.max(latSpan, 1e-9), Math.max(lngSpan, 1e-9)};
            return false;
        }
        double dy = (lat - reference[0]) / reference[3];
        double longitudeDelta = Math.abs(lng - reference[1]);
        double dx = Math.min(longitudeDelta, 360 - longitudeDelta) / reference[4];
        return Math.hypot(dx, dy) >= .5 || Math.abs(zoom - reference[2]) >= .75;
    }
}
