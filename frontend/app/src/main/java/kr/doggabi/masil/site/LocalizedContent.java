package kr.doggabi.masil.site;

import android.content.Context;

import androidx.annotation.Nullable;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

import kr.doggabi.masil.auth.AppLanguage;

/**
 * 앱에 담긴 내용(해설 대본·주제 목록·추천 질문·지도 지점)과, 서버·자산이 한국어로 주는 짧은 문구
 * (이야기 제목·출처 제목과 기관·관람 안내)의 번역본.
 *
 * 번역본은 assets/i18n/<언어 태그>/ 아래에 원본과 같은 경로로 둔다(문구 표는 phrases.json).
 * 한국어 화면이거나 번역본이 없으면 원본을 그대로 쓴다. 언어를 추가할 때는 그 폴더만 추가하면 된다.
 */
public final class LocalizedContent {

    private static final String ROOT = "i18n/";
    private static final String SEPARATOR = " · ";
    private static final Map<String, JSONObject> OVERLAYS = new HashMap<>();
    private static final Map<String, Boolean> EXISTS = new HashMap<>();

    private LocalizedContent() {
    }

    /** 화면 언어의 번역본 폴더 이름. 한국어 화면이면 null. */
    @Nullable
    public static String tag(Context context) {
        return AppLanguage.current(context).answerLanguage();
    }

    /** 번역본이 있으면 그 자산 경로, 없으면 원본 경로. */
    public static String asset(Context context, String path) {
        String tag = tag(context);
        if (tag == null) return path;
        String localized = ROOT + tag + "/" + path;
        synchronized (EXISTS) {
            Boolean known = EXISTS.get(localized);
            if (known == null) {
                try (InputStream in = context.getAssets().open(localized)) {
                    known = in.read() != -1;
                } catch (IOException missing) {
                    known = false;
                }
                EXISTS.put(localized, known);
            }
            return known ? localized : path;
        }
    }

    /** 화면 언어로 합성한 음원(.ogg)이 있으면 그 경로, 없으면 원래 음원 경로. */
    public static String audio(Context context, String path) {
        if (path == null) return null;
        int dot = path.lastIndexOf('.');
        String localized = asset(context, dot < 0 ? path : path.substring(0, dot) + ".ogg");
        return localized.startsWith(ROOT) ? localized : path;
    }

    /** 번역본 JSON. 한국어 화면이거나 번역본이 없으면 null. */
    @Nullable
    public static JSONObject overlay(Context context, String path) {
        String tag = tag(context);
        if (tag == null) return null;
        String localized = ROOT + tag + "/" + path;
        synchronized (OVERLAYS) {
            if (OVERLAYS.containsKey(localized)) return OVERLAYS.get(localized);
            JSONObject value;
            try (InputStream in = context.getAssets().open(localized)) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                for (int n; (n = in.read(buffer)) != -1; ) out.write(buffer, 0, n);
                value = new JSONObject(new String(out.toByteArray(), StandardCharsets.UTF_8));
            } catch (IOException | JSONException missing) {
                value = null;
            }
            OVERLAYS.put(localized, value);
            return value;
        }
    }

    /** 한국어로 온 짧은 문구를 화면 언어로. 문구 표에 없으면 받은 그대로 돌려준다. */
    public static String phrase(Context context, String korean) {
        if (korean == null) return null;
        JSONObject phrases = overlay(context, "phrases.json");
        if (phrases == null) return korean;
        String translated = phrases.optString(korean, "");
        if (!translated.isEmpty() || !korean.contains(SEPARATOR)) return translated.isEmpty() ? korean : translated;
        // "기관 · 제목"처럼 가운뎃점으로 이은 문구(도감의 이야기 출처)는 부분마다 옮긴다.
        StringBuilder joined = new StringBuilder();
        for (String part : korean.split(SEPARATOR)) {
            String found = phrases.optString(part, "");
            joined.append(joined.length() == 0 ? "" : SEPARATOR).append(found.isEmpty() ? part : found);
        }
        return joined.toString();
    }
}
