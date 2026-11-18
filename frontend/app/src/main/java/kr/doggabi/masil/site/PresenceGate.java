package kr.doggabi.masil.site;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

import kr.doggabi.masil.BuildConfig;
import kr.doggabi.masil.chat.AiDevConfig;

/**
 * 해설·답변 음성 시작·재개와 새 질문 전에 쓰는 현장 확인(D10).
 * 질문도 재생과 같이 기기 안에서 판정하며, 좌표는 서버로 보내지 않는다(위치기반서비스사업 신고 대상이 되지 않도록).
 * 재생은 최근 기기 측정값과 승인된 공개 위치 정책으로 판정한다.
 * 합성 좌표는 디버그 설정의 presenceMode=synthetic일 때만 사용한다.
 */
public final class PresenceGate {

    public enum Verdict { ON_SITE, OFF_SITE, UNVERIFIED }

    private final android.content.Context context;
    private final boolean internalTest;
    private final AiDevConfig config;
    private String siteId;
    private final PlaybackPresencePolicy playbackPolicy;
    private volatile Presence measured;
    private volatile long receivedAt;

    private PresenceGate(android.content.Context context, boolean internalTest, AiDevConfig config) {
        this.context = context.getApplicationContext();
        this.internalTest = internalTest;
        this.config = config;
        this.siteId = config == null ? null : config.siteId;
        PlaybackPresencePolicy policy = null;
        try (java.io.InputStream in = context.getAssets().open("presence.json")) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[4096]; int n;
            while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
            policy = new PlaybackPresencePolicy(out.toString("UTF-8"));
        } catch (Exception unavailable) { /* Missing/invalid policy cannot authorize playback. */ }
        playbackPolicy = policy;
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

    public Verdict check() { return check(siteId); }

    public Verdict check(String requestedSiteId) {
        if (!kr.doggabi.masil.location.LocationPermissionController.hasPrecise(context)) return Verdict.UNVERIFIED;
        if (internalTest && config.syntheticPresence)
            return config.presenceForSite(requestedSiteId) != null ? Verdict.ON_SITE : Verdict.UNVERIFIED;
        if (playbackPolicy == null || android.os.SystemClock.elapsedRealtime() - receivedAt > 20_000) return Verdict.UNVERIFIED;
        return playbackPolicy.check(requestedSiteId, measured, System.currentTimeMillis());
    }

    /** 질문 worker에서 실제 위치를 수집한다. 합성 위치는 명시적 내부 시험 모드만 허용한다. */
    public Presence currentPresence(String requestedSiteId, java.util.function.BooleanSupplier cancelled) {
        if (cancelled.getAsBoolean()) return null;
        if (!internalTest || !config.syntheticPresence) {
            Presence fix = DevicePresence.read(context, cancelled);
            if (!cancelled.getAsBoolean()) {
                measured = fix;
                receivedAt = android.os.SystemClock.elapsedRealtime();
            }
            return fix;
        }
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
