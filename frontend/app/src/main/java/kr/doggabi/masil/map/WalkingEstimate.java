package kr.doggabi.masil.map;

/** A disclosed straight-line estimate, never a routed walking duration. */
public final class WalkingEstimate {
    private WalkingEstimate() { }
    public static int minutes(double meters) {
        if (!Double.isFinite(meters) || meters < 0) throw new IllegalArgumentException("Invalid distance");
        return (int) Math.ceil(meters / 80.0);
    }
}
