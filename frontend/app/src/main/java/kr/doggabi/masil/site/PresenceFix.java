package kr.doggabi.masil.site;

/** Fresh measured fixes only; never replace the measurement timestamp with send time. */
public final class PresenceFix {
    private PresenceFix() { }
    public static boolean usable(double lat, double lng, double accuracy, long ageMs,
                                 long measuredAtMs, long nowMs) {
        return Double.isFinite(lat) && Math.abs(lat) <= 90
                && Double.isFinite(lng) && Math.abs(lng) <= 180
                && Double.isFinite(accuracy) && accuracy >= 0 && accuracy <= 50
                && ageMs >= 0 && ageMs <= 20_000
                && measuredAtMs > 0 && measuredAtMs >= nowMs - 20_000
                && measuredAtMs <= nowMs + 5_000;
    }
}
