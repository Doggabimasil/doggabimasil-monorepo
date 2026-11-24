package kr.doggabi.masil.narration;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;

/**
 * 기본 해설에 깔 배경음 설정. 음원 옆의 {@code <음원>.ambience.json}(배경음 경로·말소리 구간·효과음 시점)을 읽어
 * 배경음 믹서가 쓰는 주제 형태로 바꾼다. 파일이 없거나 잘못됐으면 null(기본 해설은 배경음 없이 재생).
 */
final class BasicAmbience {

    private BasicAmbience() {}

    static String assetFor(String audioAsset) {
        if (audioAsset == null || !audioAsset.endsWith(".wav")) return null;
        return audioAsset.substring(0, audioAsset.length() - 4) + ".ambience.json";
    }

    static NarrationTopic load(Context context, String siteId, String audioAsset) {
        String path = assetFor(audioAsset);
        if (path == null) return null;
        // 화면 언어의 음원은 길이와 문단 위치가 달라 배경음 설정도 그 언어 것을 쓴다.
        try (InputStream in = context.getAssets().open(kr.doggabi.masil.site.LocalizedContent.asset(context, path))) {
            return parse(read(in), siteId, audioAsset);
        } catch (IOException | JSONException | RuntimeException e) {
            return null;
        }
    }

    static NarrationTopic parse(String json, String siteId, String audioAsset) throws JSONException {
        JSONObject o = new JSONObject(json);
        String bgm = o.optString("bgmAsset", "");
        if (bgm.isEmpty()) return null;
        JSONArray array = o.optJSONArray("speech");
        long[][] speech = new long[array == null ? 0 : array.length()][];
        for (int i = 0; i < speech.length; i++) {
            JSONArray seg = array.getJSONArray(i);
            speech[i] = new long[]{seg.getLong(0), seg.getLong(1)};
        }
        java.util.List<NarrationTopic.SfxCue> cues = new java.util.ArrayList<>();
        JSONArray cueArray = o.optJSONArray("sfxCues");
        for (int i = 0; cueArray != null && i < cueArray.length(); i++) {
            JSONObject c = cueArray.getJSONObject(i);
            cues.add(new NarrationTopic.SfxCue(c.getLong("atMs"), c.getString("sfx")));
        }
        return new NarrationTopic("basic-ambience", siteId, 0, "", "", "", "", audioAsset, null,
                o.optLong("durationMs", 0), bgm, cues, speech, Collections.emptyList());
    }

    private static String read(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        return out.toString(StandardCharsets.UTF_8.name());
    }
}
