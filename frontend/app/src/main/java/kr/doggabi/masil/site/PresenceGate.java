package kr.doggabi.masil.site;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

import kr.doggabi.masil.BuildConfig;
import kr.doggabi.masil.chat.AiDevConfig;

/**
 * 해설·답변 음성 시작·재개와 새 질문 전에 쓰는 현장 확인(D10).
 * 실측 허용 지점·위치 판정이 연결되기 전이므로, 명시적 개발 설정이 있는 디버그 빌드만
 * 내부 시험용 합성 위치를 사용하고 그 외에는 확인 불가로 막는다. 합성 통과를 실제 현장 인증으로 보고하지 않는다.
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
        return internalTest && config.presenceForSite(siteId) != null ? Verdict.ON_SITE : Verdict.UNVERIFIED;
    }

    /** 새 질문에 붙일 위치. 측정 시각은 전송 시점 UTC. 설정 파일이 없으면 null. */
    public Presence currentPresence(String requestedSiteId) {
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
