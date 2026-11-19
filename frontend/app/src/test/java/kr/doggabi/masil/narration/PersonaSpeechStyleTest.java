package kr.doggabi.masil.narration;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 해설 대본·추천 답변이 AI 답변과 같은 인물 말투를 쓰는지 확인한다(2026-11-18 인물 설계서 기준).
 * 정릉 신덕왕후는 사극체(~옵니다), 의릉 경종은 하오체(~이오/~소), 심우장 한용운은 ~입니다/~습니다. 세 인물 모두 해요체를 쓰지 않는다.
 */
public class PersonaSpeechStyleTest {

    private static final Path ASSETS = Paths.get("src/main/assets");
    /** 기본 해설 대본은 frontend/narration에 있고 빌드 때 assets로 복사된다(app/build.gradle syncNarrationTranscript). */
    private static final Path SCRIPTS = Paths.get("..", "narration");
    /** narration/check_endings.py의 HAEYO와 같은 해요체 어미 목록. */
    private static final Pattern HAEYO = Pattern.compile(
            "(어요|아요|에요|예요|세요|지요|죠|까요|고요|해요|네요|게요|든요|래요|데요|군요|가요|워요|여요|져요|혀요|봐요|줘요|와요|려요|대요|나요)$");

    /** 사극체 어미. '나옵니다'처럼 동사 '나오다'의 '옵니다'는 잡지 않는다. */
    private static final Pattern COURT = Pattern.compile("(사옵니다|이옵니다|하옵니다|되옵니다|옵소서|사옵니까)");

    private static String read(Path path) throws Exception {
        return new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
    }

    private static List<String> sentences(String text) {
        List<String> out = new ArrayList<>();
        for (String s : text.split("(?<=[.?!])\\s+")) {
            String t = s.trim().replaceAll("[\\s\"'”’.!?…]+$", "");
            if (!t.isEmpty()) out.add(t);
        }
        return out;
    }

    private static List<String> siteTexts(String basic, String topicPrefix, String suggested) throws Exception {
        List<String> texts = new ArrayList<>();
        texts.add(read(SCRIPTS.resolve(basic)));
        int topics = 0;
        try (var files = Files.list(ASSETS.resolve("narration/topics"))) {
            for (Path p : (Iterable<Path>) files.sorted()::iterator) {
                String name = p.getFileName().toString();
                if (name.startsWith(topicPrefix) && name.endsWith(".txt")) { texts.add(read(p)); topics++; }
            }
        }
        assertEquals(topicPrefix + " 주제 해설 6편", 6, topics);
        JSONArray items = new JSONObject(read(ASSETS.resolve(suggested))).getJSONArray("items");
        for (int i = 0; i < items.length(); i++) texts.add(items.getJSONObject(i).getString("text"));
        return texts;
    }

    private static void assertNoHaeyo(List<String> texts) {
        for (String text : texts) {
            for (String s : sentences(text)) assertFalse("해요체: " + s, HAEYO.matcher(s).find());
        }
    }

    /** 질문 화면 인사말(res/values/yeon_voice.xml)을 이름으로 읽는다. */
    private static String greeting(String name) throws Exception {
        String xml = read(Paths.get("src/main/res/values/yeon_voice.xml"));
        java.util.regex.Matcher m = Pattern.compile("<string name=\"" + name + "\">([^<]*)</string>").matcher(xml);
        assertTrue(name + " 문구가 있어야 함", m.find());
        return m.group(1).replace("\\n", "\n");
    }

    @Test
    public void questionGreetingsFollowEachPersona() throws Exception {
        for (String name : new String[]{"voice_greeting", "voice_greeting_bubble"}) {
            String text = greeting(name);
            assertNoHaeyo(List.of(text));
            assertTrue("정릉 인사말은 사극체: " + text, COURT.matcher(text).find());
        }
        for (String name : new String[]{"voice_greeting_uireung", "voice_greeting_bubble_uireung"}) {
            String text = greeting(name);
            assertNoHaeyo(List.of(text));
            assertFalse("경종 인사말에 사극체 없음: " + text, COURT.matcher(text).find());
            assertTrue("경종 인사말은 하오체(~시오): " + text, text.contains("시오"));
        }
        for (String name : new String[]{"voice_greeting_simwoojang", "voice_greeting_bubble_simwoojang"}) {
            String text = greeting(name);
            assertNoHaeyo(List.of(text));
            assertFalse("한용운 인사말에 사극체 없음: " + text, COURT.matcher(text).find());
            assertTrue("한용운 인사말은 ~십시오: " + text, text.contains("십시오"));
        }
        for (String name : new String[]{"voice_greeting", "voice_greeting_bubble", "voice_greeting_uireung",
                "voice_greeting_bubble_uireung", "voice_greeting_simwoojang", "voice_greeting_bubble_simwoojang"}) {
            assertFalse("하게체 '~게나' 없음: " + name, greeting(name).contains("게나"));
        }
    }

    @Test
    public void jeongneungSpeaksInCourtStyle() throws Exception {
        List<String> texts = siteTexts("jeongneung_01.txt", "jn_topic_", "suggested/jeongneung-01.json");
        assertNoHaeyo(texts);
        for (String text : texts) assertTrue("사극체 어미가 있어야 함", COURT.matcher(text).find());
    }

    @Test
    public void uireungSpeaksInHaoStyle() throws Exception {
        List<String> texts = siteTexts("uireung_01.txt", "ur_topic_", "suggested/uireung-01.json");
        assertNoHaeyo(texts);
        for (String text : texts) {
            assertFalse("경종은 사극체를 쓰지 않음", COURT.matcher(text).find());
            assertFalse("경종은 ~입니다를 쓰지 않음", text.contains("습니다") || text.contains("입니다"));
        }
    }

    @Test
    public void simwoojangSpeaksInFormalModernStyle() throws Exception {
        List<String> texts = siteTexts("simwoojang_01.txt", "sj_topic_", "suggested/simwoojang-01.json");
        assertNoHaeyo(texts);
        for (String text : texts) {
            assertFalse("한용운은 사극체를 쓰지 않음", COURT.matcher(text).find());
            assertTrue("~입니다/~습니다 어미가 있어야 함", text.contains("니다"));
        }
    }
}
