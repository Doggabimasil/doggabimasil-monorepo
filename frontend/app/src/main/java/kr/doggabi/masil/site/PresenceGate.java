package kr.doggabi.masil.site;

import kr.doggabi.masil.BuildConfig;
import kr.doggabi.masil.chat.AiDevConfig;

/**
 * 해설·답변 음성 시작·재개와 새 질문 전에 쓰는 현장 확인(D10).
 * 해설과 질문 모두 최근 기기 측정값과 승인된 공개 위치 정책(assets/presence.json)으로 기기 안에서 판정한다.
 * 측정 좌표는 기기 밖(서버)으로 보내지 않는다. 질문 요청에는 판정 결과만 실린다.
 * 디버그 설정의 presenceMode=synthetic이면 설정에 등록된 장소만 현장으로 본다(좌표는 쓰지 않음).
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

    /**
     * 기기 위치를 새로 측정해 이 안에만 보관한다(판정용, 저장·전송 없음). 백그라운드 스레드에서 부른다.
     * 합성 시험 모드에서는 측정하지 않는다.
     */
    public void refreshLocation(java.util.function.BooleanSupplier cancelled) {
        if (cancelled.getAsBoolean()) return;
        if (internalTest && config.syntheticPresence) return;
        Presence fix = DevicePresence.read(context, cancelled);
        if (!cancelled.getAsBoolean()) {
            measured = fix;
            receivedAt = android.os.SystemClock.elapsedRealtime();
        }
    }

    /** 새 질문 전 현장 판정. 해설과 같은 기준(check)으로 기기 안에서만 판정한다. 백그라운드 스레드에서 부른다. */
    public Verdict verifyForQuestion(String requestedSiteId, java.util.function.BooleanSupplier cancelled) {
        refreshLocation(cancelled);
        if (cancelled.getAsBoolean()) return Verdict.UNVERIFIED;
        return check(requestedSiteId);
    }
}
