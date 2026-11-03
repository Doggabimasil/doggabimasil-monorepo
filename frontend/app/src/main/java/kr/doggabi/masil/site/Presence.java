package kr.doggabi.masil.site;

/** 현장 확인에 쓰는 위치 한 번. 저장하지 않고 판정·새 질문 전송에만 일시 사용한다. */
public final class Presence {
    public final double latitude;
    public final double longitude;
    public final double accuracyMeters;
    /** 측정 시각(UTC, ISO-8601). */
    public final String measuredAt;

    public Presence(double latitude, double longitude, double accuracyMeters, String measuredAt) {
        this.latitude = latitude;
        this.longitude = longitude;
        this.accuracyMeters = accuracyMeters;
        this.measuredAt = measuredAt;
    }
}
