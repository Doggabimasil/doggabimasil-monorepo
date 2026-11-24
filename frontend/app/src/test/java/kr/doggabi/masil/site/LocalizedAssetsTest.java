package kr.doggabi.masil.site;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Iterator;
import java.util.regex.Pattern;

import kr.doggabi.masil.auth.AppLanguage;

/**
 * 한국어가 아닌 화면 언어마다 번역본(assets/i18n/<언어>/)이 빠짐없이 있는지 확인한다.
 * 언어를 추가하면 이 검사가 그 언어 폴더에 무엇이 더 필요한지 알려 준다.
 */
public class LocalizedAssetsTest {

    private static final File ASSETS = new File("src/main/assets");
    private static final File NARRATION = new File("../narration");
    private static final Pattern HANGUL = Pattern.compile("[가-힣]");

    private static String read(File file) throws Exception {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    private static int paragraphs(String text) {
        return text.trim().split("\\n\\s*\\n").length;
    }

    private static void sameShape(String asset, File korean, File translated) throws Exception {
        assertTrue("번역본 없음: " + translated, translated.isFile());
        String text = read(translated);
        assertEquals("문단 수가 다름: " + asset, paragraphs(read(korean)), paragraphs(text));
        assertFalse("한글이 남음: " + translated, HANGUL.matcher(text).find());
    }

    @Test
    public void everyLanguageHasEveryTranscriptTopicQuestionAndMapPoint() throws Exception {
        JSONArray topics = new JSONObject(read(new File(ASSETS, "narration/topics/catalog.json"))).getJSONArray("narrations");
        for (AppLanguage language : AppLanguage.values()) {
            if (language == AppLanguage.KOREAN) continue;
            File base = new File(ASSETS, "i18n/" + language.tag);
            assertTrue("번역본 폴더 없음: " + base, base.isDirectory());
            for (String main : new String[]{"jeongneung_01", "uireung_01", "simwoojang_01"}) {
                sameShape(main, new File(NARRATION, main + ".txt"), new File(base, "narration/" + main + ".txt"));
            }
            JSONObject catalog = new JSONObject(read(new File(base, "narration/topics/catalog.json"))).getJSONObject("narrations");
            for (int i = 0; i < topics.length(); i++) {
                JSONObject topic = topics.getJSONObject(i);
                String script = topic.getString("scriptAsset");
                sameShape(script, new File(ASSETS, script), new File(base, script));
                JSONObject text = catalog.getJSONObject(topic.getString("narrationId"));
                for (String field : new String[]{"category", "title", "description"}) {
                    assertFalse(language.tag + " " + topic.getString("narrationId") + " " + field,
                            text.getString(field).isEmpty() || HANGUL.matcher(text.getString(field)).find());
                }
            }
            for (String story : new String[]{"jeongneung-01", "uireung-01", "simwoojang-01"}) {
                JSONArray items = new JSONObject(read(new File(ASSETS, "suggested/" + story + ".json"))).getJSONArray("items");
                JSONObject translated = new JSONObject(read(new File(base, "suggested/" + story + ".json"))).getJSONObject("items");
                for (int i = 0; i < items.length(); i++) {
                    JSONObject text = translated.getJSONObject(items.getJSONObject(i).getString("id"));
                    assertFalse(HANGUL.matcher(text.getString("question") + text.getString("text")).find());
                }
            }
            JSONObject points = new JSONObject(read(new File(base, "map/points.json"))).getJSONObject("points");
            for (String asset : new String[]{"map/site-map-points-v3.json", "map/uireung-naver-points-v1.json"}) {
                JSONArray rows = new JSONObject(read(new File(ASSETS, asset))).getJSONArray("points");
                for (int i = 0; i < rows.length(); i++) {
                    assertFalse(points.getJSONObject(rows.getJSONObject(i).getString("pointId")).getString("name").isEmpty());
                }
            }
        }
    }

    /** 해설·추천 답 음성과 청취 구간 묶음이 언어마다 있고, 서버가 검사에 쓰는 묶음 사본과 같다. */
    @Test
    public void everyLanguageHasItsOwnAudioAndListeningBundle() throws Exception {
        JSONArray topics = new JSONObject(read(new File(ASSETS, "narration/topics/catalog.json"))).getJSONArray("narrations");
        for (AppLanguage language : AppLanguage.values()) {
            if (language == AppLanguage.KOREAN) continue;
            File base = new File(ASSETS, "i18n/" + language.tag);
            JSONObject catalog = new JSONObject(read(new File(base, "narration/topics/catalog.json"))).getJSONObject("narrations");
            java.util.Map<String, Long> durations = new java.util.HashMap<>();
            for (int i = 0; i < topics.length(); i++) {
                JSONObject entry = catalog.getJSONObject(topics.getJSONObject(i).getString("narrationId"));
                assertTrue(entry.getString("audioAsset"), new File(ASSETS, entry.getString("audioAsset")).isFile());
                assertTrue(entry.getLong("durationMs") > 0 && entry.getJSONArray("speech").length() > 0);
                durations.put(topics.getJSONObject(i).getString("narrationId"), entry.getLong("durationMs"));
            }
            for (String site : new String[]{"jeongneung", "uireung", "simwoojang"}) {
                assertTrue(new File(base, "narration/" + site + "_01.ogg").isFile());
                JSONObject ambience = new JSONObject(read(new File(base, "narration/" + site + "_01.ambience.json")));
                String name = site + "-listening-bundle.json";
                JSONObject bundle = new JSONObject(read(new File(base, "collection/" + name)));
                JSONArray tracks = bundle.getJSONArray("tracks");
                assertEquals(7, tracks.length());
                long offset = 0;
                for (int i = 0; i < tracks.length(); i++) {
                    JSONObject track = tracks.getJSONObject(i);
                    File audio = new File(ASSETS, track.getString("audioAsset"));
                    assertTrue(audio.toString(), audio.isFile());
                    assertEquals(offset, track.getLong("offsetMs"));
                    StringBuilder sha = new StringBuilder();
                    for (byte b : java.security.MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(audio.toPath()))) {
                        sha.append(String.format("%02x", b));
                    }
                    assertEquals("음원이 묶음과 다름: " + audio, track.getString("audioSha256"), sha.toString());
                    // 재생 화면이 쓰는 길이(주제 목록·배경음 설정)와 묶음의 길이가 같아야 청취 구간이 기록된다.
                    long expected = i == 0 ? ambience.getLong("durationMs") : durations.get(track.getString("trackId"));
                    assertEquals(track.getString("trackId"), expected, track.getLong("durationMs"));
                    offset += track.getLong("durationMs");
                }
                assertEquals(offset, bundle.getLong("totalDurationMs"));
                File server = new File("../../backend/src/main/resources/collection/i18n/" + language.tag + "/" + name);
                assertTrue("서버용 묶음 없음(build_localized_audio.py가 만든다): " + server, server.isFile());
                assertEquals("앱과 서버의 묶음이 다름: " + name, bundle.toString(), new JSONObject(read(server)).toString());
            }
            for (String story : new String[]{"jeongneung-01", "uireung-01", "simwoojang-01"}) {
                JSONObject items = new JSONObject(read(new File(base, "suggested/" + story + ".json"))).getJSONObject("items");
                for (Iterator<String> ids = items.keys(); ids.hasNext(); ) {
                    File voice = new File(base, "suggested/" + story + "/" + ids.next() + ".wav");
                    assertTrue("추천 답 음성 없음: " + voice, voice.isFile());
                }
            }
        }
    }

    @Test
    public void phraseTablesCoverStoryTitlesAndVisitingInformation() throws Exception {
        JSONArray visiting = new JSONObject(read(new File("../../docs/content/site-visiting-info-v1.json"))).getJSONArray("items");
        for (AppLanguage language : AppLanguage.values()) {
            if (language == AppLanguage.KOREAN) continue;
            JSONObject phrases = new JSONObject(read(new File(ASSETS, "i18n/" + language.tag + "/phrases.json")));
            for (Iterator<String> keys = phrases.keys(); keys.hasNext(); ) {
                String key = keys.next();
                assertFalse("번역에 한글이 남음: " + key, HANGUL.matcher(phrases.getString(key)).find());
            }
            for (String title : new String[]{"도성 밖으로 옮겨진 능", "위아래로 놓인 두 봉분", "북쪽을 향한 집"}) {
                assertTrue(language.tag + " 이야기 제목: " + title, phrases.has(title));
            }
            for (int i = 0; i < visiting.length(); i++) {
                JSONObject item = visiting.getJSONObject(i);
                assertTrue(language.tag + " 휴무: " + item.getString("regularClosure"), phrases.has(item.getString("regularClosure")));
                JSONArray seasons = item.getJSONArray("seasons");
                for (int s = 0; s < seasons.length(); s++) {
                    assertTrue(language.tag + " 기간: " + seasons.getJSONObject(s).getString("label"),
                            phrases.has(seasons.getJSONObject(s).getString("label")));
                }
            }
        }
    }
}
