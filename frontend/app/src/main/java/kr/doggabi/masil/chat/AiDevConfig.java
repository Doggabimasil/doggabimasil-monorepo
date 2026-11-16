package kr.doggabi.masil.chat;

import android.content.Context;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

import kr.doggabi.masil.BuildConfig;

/**
 * 서버 실행 도구(start_ai_handoff.py)가 만든 app-development.json을 디버그 앱에서만 읽는다.
 * 파일은 adb로 앱 내부 저장소에 넣으며(frontend/scripts/push-ai-dev-config.ps1) Git·APK에 포함하지 않는다.
 * 개발 토큰·합성 위치는 loopback 내부 시험용이며 실제 로그인·현장 인증이 아니다.
 */
public final class AiDevConfig {

    public static final String FILE_NAME = "app-development.json";

    public final String baseUrl;
    public final String token;
    public final boolean firebaseAuth;
    public final boolean syntheticPresence;
    public final String siteId;
    public final String storyId;
    public final double latitude;
    public final double longitude;
    public final double accuracyMeters;
    private final Map<String, TestLocation> presenceBySite;

    /** 개발 전용 합성 위치. 실제 현장 판정에 사용하지 않는다. */
    public static final class TestLocation {
        public final double latitude, longitude, accuracyMeters;

        private TestLocation(JSONObject value) throws JSONException {
            latitude = value.getDouble("latitude");
            longitude = value.getDouble("longitude");
            accuracyMeters = value.getDouble("accuracyMeters");
            if (!Double.isFinite(latitude) || Math.abs(latitude) > 90
                    || !Double.isFinite(longitude) || Math.abs(longitude) > 180
                    || !Double.isFinite(accuracyMeters) || accuracyMeters <= 0) {
                throw new IllegalArgumentException("Invalid test location");
            }
        }
    }

    /** 등록된 장소만 반환한다. 새 장소도 설정 데이터로 추가하며 다른 장소로 대체하지 않는다. */
    public TestLocation presenceForSite(String siteId) {
        return presenceBySite.get(siteId);
    }

    private AiDevConfig(String baseUrl, String token, String siteId, String storyId,
                        double latitude, double longitude, double accuracyMeters, boolean firebaseAuth,
                        Map<String, TestLocation> presenceBySite, boolean syntheticPresence) {
        this.baseUrl = baseUrl;
        this.token = token;
        this.firebaseAuth = firebaseAuth;
        this.syntheticPresence = syntheticPresence;
        this.siteId = siteId;
        this.storyId = storyId;
        this.latitude = latitude;
        this.longitude = longitude;
        this.accuracyMeters = accuracyMeters;
        this.presenceBySite = Collections.unmodifiableMap(new HashMap<>(presenceBySite));
    }

    /** 디버그 빌드에서 설정 파일이 있으면 읽고, 없거나 잘못됐으면 null(공통 서버·Firebase 설정 사용). */
    public static AiDevConfig load(Context context) {
        if (!BuildConfig.DEBUG) return null;
        File file = new File(context.getFilesDir(), FILE_NAME);
        if (!file.isFile()) return null;
        try (InputStream in = new FileInputStream(file)) {
            return parse(read(in));
        } catch (IOException | JSONException | IllegalArgumentException e) {
            return null;
        }
    }

    static AiDevConfig parse(String json) throws JSONException {
        JSONObject root = new JSONObject(json);
        String baseUrl = root.getString("baseUrl");
        // 개발 토큰은 loopback(adb reverse)으로만 보낸다.
        if (!QuestionEndpoint.allowed(baseUrl, true) || !baseUrl.startsWith("http://")) {
            throw new IllegalArgumentException("loopback only");
        }
        JSONObject auth = root.getJSONObject("auth");
        String siteId = root.optString("siteId", "");
        String storyId = root.optString("storyId", "");
        Map<String, TestLocation> points = new HashMap<>();
        TestLocation legacy = null;
        if (root.has("presence")) {
            if (siteId.isBlank()) throw new IllegalArgumentException("Legacy presence needs a site");
            legacy = new TestLocation(root.getJSONObject("presence"));
            points.put(siteId, legacy);
        }
        if (root.has("presenceBySite")) {
            JSONObject locations = root.getJSONObject("presenceBySite");
            Iterator<String> ids = locations.keys();
            while (ids.hasNext()) {
                String id = ids.next();
                if (id.isBlank()) throw new IllegalArgumentException("Empty test site");
                points.put(id, new TestLocation(locations.getJSONObject(id)));
            }
        }
        String presenceMode = root.optString("presenceMode", "device");
        if (!presenceMode.equals("device") && !presenceMode.equals("synthetic")) throw new IllegalArgumentException("Unknown presence mode");
        String mode = auth.optString("mode", "developmentToken");
        if (!mode.equals("firebase") && !mode.equals("developmentToken")) throw new IllegalArgumentException("Unknown auth mode");
        return new AiDevConfig(baseUrl.replaceAll("/+$", ""), mode.equals("firebase") ? null : auth.getString("developmentToken"),
                siteId, storyId, legacy == null ? Double.NaN : legacy.latitude,
                legacy == null ? Double.NaN : legacy.longitude,
                legacy == null ? Double.NaN : legacy.accuracyMeters, mode.equals("firebase"), points, presenceMode.equals("synthetic"));
    }

    private static String read(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int n;
        while ((n = in.read(buffer)) > 0) out.write(buffer, 0, n);
        return out.toString(StandardCharsets.UTF_8.name());
    }
}
