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
    public final String siteId;
    public final String storyId;
    public final double latitude;
    public final double longitude;
    public final double accuracyMeters;

    private AiDevConfig(String baseUrl, String token, String siteId, String storyId,
                        double latitude, double longitude, double accuracyMeters, boolean firebaseAuth) {
        this.baseUrl = baseUrl;
        this.token = token;
        this.firebaseAuth = firebaseAuth;
        this.siteId = siteId;
        this.storyId = storyId;
        this.latitude = latitude;
        this.longitude = longitude;
        this.accuracyMeters = accuracyMeters;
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
        JSONObject presence = root.getJSONObject("presence");
        String mode = auth.optString("mode", "developmentToken");
        if (!mode.equals("firebase") && !mode.equals("developmentToken")) throw new IllegalArgumentException("Unknown auth mode");
        return new AiDevConfig(baseUrl.replaceAll("/+$", ""), mode.equals("firebase") ? null : auth.getString("developmentToken"),
                root.getString("siteId"), root.getString("storyId"),
                presence.getDouble("latitude"), presence.getDouble("longitude"),
                presence.getDouble("accuracyMeters"), mode.equals("firebase"));
    }

    private static String read(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int n;
        while ((n = in.read(buffer)) > 0) out.write(buffer, 0, n);
        return out.toString(StandardCharsets.UTF_8.name());
    }
}
