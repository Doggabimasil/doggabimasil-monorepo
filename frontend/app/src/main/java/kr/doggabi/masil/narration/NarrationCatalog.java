package kr.doggabi.masil.narration;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * assets/narration/topics/catalog.json 에서 주제별 해설 목록을 읽는다.
 * 목록에 음성 경로가 있어도 실제 파일이 없으면 "준비 중"으로 바꿔, 재생에 성공한 것처럼 보이지 않게 한다.
 */
public final class NarrationCatalog {

    public static final String ASSET = "narration/topics/catalog.json";

    /** 파일 존재 확인을 테스트에서 바꿔 끼울 수 있게 분리한다. */
    public interface AssetCheck {
        boolean exists(String path);
    }

    private final List<NarrationTopic> topics;

    public NarrationCatalog(List<NarrationTopic> topics) {
        List<NarrationTopic> sorted = new ArrayList<>(topics);
        Collections.sort(sorted, Comparator.comparingInt(t -> t.displayOrder));
        this.topics = Collections.unmodifiableList(sorted);
    }

    public static NarrationCatalog empty() {
        return new NarrationCatalog(Collections.emptyList());
    }

    public List<NarrationTopic> all() {
        return topics;
    }

    public List<NarrationTopic> forSite(String siteId) {
        List<NarrationTopic> out = new ArrayList<>();
        for (NarrationTopic t : topics) if (t.siteId.equals(siteId)) out.add(t);
        return out;
    }

    public NarrationTopic find(String narrationId) {
        for (NarrationTopic t : topics) if (t.narrationId.equals(narrationId)) return t;
        return null;
    }

    /** 앱 assets에서 읽는다. 목록 파일이 없거나 깨졌으면 빈 목록(기존 기본 해설만 동작). */
    public static NarrationCatalog load(Context context) {
        try (InputStream in = context.getAssets().open(ASSET)) {
            return parse(readAll(in), path -> {
                try (InputStream probe = context.getAssets().open(path)) {
                    return probe.read() != -1;
                } catch (IOException e) {
                    return false;
                }
            }, kr.doggabi.masil.site.LocalizedContent.overlay(context, ASSET));
        } catch (IOException | JSONException | RuntimeException e) {
            return empty();
        }
    }

    public static NarrationCatalog parse(String json, AssetCheck assets) throws JSONException {
        return parse(json, assets, null);
    }

    /** translated: 화면 언어의 분류·제목·설명({narrations: {narrationId: {...}}}). 없으면 한국어 그대로. */
    public static NarrationCatalog parse(String json, AssetCheck assets, JSONObject translated) throws JSONException {
        JSONObject texts = translated == null ? null : translated.optJSONObject("narrations");
        JSONArray items = new JSONObject(json).getJSONArray("narrations");
        List<NarrationTopic> topics = new ArrayList<>();
        for (int i = 0; i < items.length(); i++) {
            JSONObject o = items.getJSONObject(i);
            JSONObject text = texts == null ? null : texts.optJSONObject(o.getString("narrationId"));
            if (text == null) text = o;
            // 화면 언어로 합성한 음원이 있으면 그 음원의 경로·길이·말소리 구간·효과음 시점을 쓴다.
            JSONObject sound = text.has("audioAsset") && assets.exists(text.optString("audioAsset")) ? text : o;
            List<NarrationTopic.SfxCue> cues = new ArrayList<>();
            JSONArray cueArray = sound.optJSONArray("sfxCues");
            if (cueArray != null) {
                for (int c = 0; c < cueArray.length(); c++) {
                    JSONObject cue = cueArray.getJSONObject(c);
                    cues.add(new NarrationTopic.SfxCue(cue.getLong("atMs"), cue.getString("sfx")));
                }
            }
            JSONArray speechArray = sound.optJSONArray("speech");
            long[][] speech = new long[speechArray == null ? 0 : speechArray.length()][];
            for (int s = 0; s < speech.length; s++) {
                JSONArray seg = speechArray.getJSONArray(s);
                speech[s] = new long[]{seg.getLong(0), seg.getLong(1)};
            }
            List<NarrationTopic.SourceReference> sources = new ArrayList<>();
            JSONArray sourceArray = o.optJSONArray("sourceReferences");
            if (sourceArray != null) {
                for (int s = 0; s < sourceArray.length(); s++) {
                    JSONObject src = sourceArray.getJSONObject(s);
                    sources.add(new NarrationTopic.SourceReference(src.getString("publisher"),
                            src.getString("title"), src.optString("url", null)));
                }
            }
            String audio = optText(sound, "audioAsset");
            NarrationTopic topic = new NarrationTopic(
                    o.getString("narrationId"), o.getString("siteId"), o.getInt("displayOrder"),
                    text.optString("category", o.optString("category", "")), text.optString("title", o.getString("title")),
                    text.optString("description", o.optString("description", "")),
                    o.getString("scriptAsset"), audio, optText(o, "audioUrl"), sound.optLong("durationMs", 0),
                    optText(o, "bgmAsset"), cues, speech, sources);
            if (audio != null && !assets.exists(audio)) topic = topic.withoutAudio();
            topics.add(topic);
        }
        return new NarrationCatalog(topics);
    }

    private static String optText(JSONObject o, String key) {
        if (o.isNull(key)) return null;
        String value = o.optString(key, "");
        return value.isEmpty() ? null : value;
    }

    private static String readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        for (int n; (n = in.read(buf)) != -1; ) out.write(buf, 0, n);
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }
}
