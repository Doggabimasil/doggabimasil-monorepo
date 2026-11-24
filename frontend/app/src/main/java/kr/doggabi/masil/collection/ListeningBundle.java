package kr.doggabi.masil.collection;

import android.content.Context;
import org.json.JSONObject;
import org.json.JSONArray;
import org.json.JSONException;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** 음원별 고유 구간을 하나의 장소 청취 타임라인으로 옮기는 고정 콘텐츠 메타데이터. */
public final class ListeningBundle {
    public static final class Track {
        public final String id;
        public final long durationMs, offsetMs;
        Track(String id, long duration, long offset) { this.id=id; durationMs=duration; offsetMs=offset; }
    }
    public final String storyId, version;
    public final long totalDurationMs;
    private final Map<String, Track> tracks;

    private ListeningBundle(String story, String version, long total, Map<String, Track> tracks) {
        storyId=story; this.version=version; totalDurationMs=total;
        this.tracks=Collections.unmodifiableMap(tracks);
    }

    public Track track(String id) { return tracks.get(id); }
    public int trackCount() { return tracks.size(); }

    public static ListeningBundle parse(String json) throws JSONException {
        JSONObject root=new JSONObject(json);
        String story=root.getString("storyId"), version=root.getString("version");
        long total=root.getLong("totalDurationMs"), offset=0;
        if (story.isBlank() || version.isBlank() || total<=0 || total>10_800_000) throw new JSONException("Invalid bundle");
        Map<String, Track> tracks=new LinkedHashMap<>();
        JSONArray array=root.getJSONArray("tracks");
        for(int i=0;i<array.length();i++) {
            JSONObject item=array.getJSONObject(i);
            String id=item.getString("trackId"); long duration=item.getLong("durationMs");
            if(id.isBlank() || tracks.containsKey(id) || duration<=0 || item.getLong("offsetMs")!=offset)
                throw new JSONException("Invalid track timeline");
            tracks.put(id,new Track(id,duration,offset));
            offset=Math.addExact(offset,duration);
        }
        if(tracks.isEmpty() || offset!=total) throw new JSONException("Incomplete bundle");
        return new ListeningBundle(story,version,total,tracks);
    }

    /** 앱 자산 경로. 정릉·의릉·심우장 기본 이야기(SITE-01)만 묶음이 있고, 그 밖은 null. */
    static String assetPath(String storyId) {
        if(storyId==null) return null;
        switch(storyId) {
            case "JEONGNEUNG-01": return "collection/jeongneung-listening-bundle.json";
            case "UIREUNG-01": return "collection/uireung-listening-bundle.json";
            case "SIMWOOJANG-01": return "collection/simwoojang-listening-bundle.json";
            default: return null;
        }
    }

    /** 미구성·불일치 시 기본 음원만으로 수집 자격을 만들지 않는다. */
    public static ListeningBundle load(Context context, String storyId) {
        String asset=assetPath(storyId);
        if(asset==null) return null;
        // 화면 언어의 음원은 길이가 달라 청취 구간 묶음도 그 언어 것을 쓴다(없으면 한국어 음원 기준).
        asset=kr.doggabi.masil.site.LocalizedContent.asset(context,asset);
        try(var in=context.getAssets().open(asset);
            var bytes=new java.io.ByteArrayOutputStream()) {
            byte[] buffer=new byte[4096]; int n;
            while((n=in.read(buffer))!=-1) bytes.write(buffer,0,n);
            ListeningBundle bundle=parse(bytes.toString(StandardCharsets.UTF_8.name()));
            return storyId.equals(bundle.storyId) ? bundle : null;
        } catch(Exception unavailable) { return null; }
    }
}
