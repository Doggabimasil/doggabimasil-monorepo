package kr.doggabi.masil.site;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

import kr.doggabi.masil.BuildConfig;
import kr.doggabi.masil.chat.AiDevConfig;

/**
 * 해설·답변 음성 시작·재개와 새 질문 전에 쓰는 현장 확인(D10).
 * 질문은 기기 측정값을 수집하고 서버가 현장 여부를 판정한다.
 * 재생용 동기 check()의 실제 현장 판정은 별도 연결 전까지 확인 불가로 유지한다.
 * 합성 좌표는 디버그 설정의 presenceMode=synthetic일 때만 사용한다.
 */
public final class PresenceGate {

    public enum Verdict { ON_SITE, OFF_SITE, UNVERIFIED }

    private final android.content.Context context;
    private final boolean internalTest;
    private final AiDevConfig config;
    private String siteId;

    private PresenceGate(android.content.Context context, boolean internalTest, AiDevConfig config) {
        this.context = context.getApplicationContext();
        this.internalTest = internalTest;
        this.config = config;
        this.siteId = config == null ? null : config.siteId;
    }

    public static PresenceGate forBuild(android.content.Context context, AiDevConfig config) {
        return new PresenceGate(context, BuildConfig.DEBUG && config != null, config);
    }

    /** 합성 값으로 통과시키는 내부 시험 상태인지. 화면에 표시한다. */
    public boolean isInternalTest() {
        return internalTest;
    }

    /** 표시 중인 장소의 지점만 사용하며, 설정 없는 장소에 다른 좌표를 재사용하지 않는다. */
    public void selectSite(String siteId) {
        this.siteId = siteId;
    }

    public Verdict check() {
        if (!kr.doggabi.masil.location.LocationPermissionController.hasPrecise(context)) return Verdict.UNVERIFIED;
        return internalTest && config.syntheticPresence && config.presenceForSite(siteId) != null ? Verdict.ON_SITE : Verdict.UNVERIFIED;
    }

    /** 질문 worker에서 실제 위치를 수집한다. 합성 위치는 명시적 내부 시험 모드만 허용한다. */
    public Presence currentPresence(String requestedSiteId, java.util.function.BooleanSupplier cancelled) {
        if (cancelled.getAsBoolean()) return null;
        if (!internalTest || !config.syntheticPresence) return DevicePresence.read(context, cancelled);
        if (!internalTest || config == null
                || !kr.doggabi.masil.location.LocationPermissionController.hasPrecise(context)) return null;
        AiDevConfig.TestLocation point = config.presenceForSite(requestedSiteId);
        if (point == null) return null;
        SimpleDateFormat utc = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.ROOT);
        utc.setTimeZone(TimeZone.getTimeZone("UTC"));
        return new Presence(point.latitude, point.longitude, point.accuracyMeters,
                utc.format(new Date()));
    }
}
