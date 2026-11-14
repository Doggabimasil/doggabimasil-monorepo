package kr.doggabi.masil.location;

/** Map-display quality only. These limits do not certify a heritage visit. */
public final class MapLocationFix {
    public static final long MAX_AGE_MS = 120_000;
    private MapLocationFix() { }
    public static boolean usable(double lat, double lng, float accuracy, long ageMillis) {
        return Double.isFinite(lat) && Math.abs(lat) <= 90 && Double.isFinite(lng) && Math.abs(lng) <= 180
                && Float.isFinite(accuracy) && accuracy > 0 && accuracy <= 5_000
                && ageMillis >= 0 && ageMillis < MAX_AGE_MS;
    }
}
