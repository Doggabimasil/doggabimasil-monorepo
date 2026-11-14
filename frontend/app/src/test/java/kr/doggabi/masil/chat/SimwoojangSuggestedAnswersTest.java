package kr.doggabi.masil.chat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/** 심우장 추천 질문은 기존 예상 질문(Q1~Q8)이고, 답변마다 같은 화자 음성 파일이 있다. */
public class SimwoojangSuggestedAnswersTest {

    private static final Path ASSETS = Paths.get("src/main/assets");

    @Test
    public void simwoojangAnswersHaveVoiceFilesAndSources() throws Exception {
        String json = new String(Files.readAllBytes(ASSETS.resolve(SuggestedAnswers.assetPath("SIMWOOJANG-01"))),
                StandardCharsets.UTF_8);
        SuggestedAnswers answers = SuggestedAnswers.parse(json, "SIMWOOJANG", "SIMWOOJANG-01");
        assertEquals(8, answers.items.size());
        for (SuggestedAnswers.Item item : answers.items) {
            assertTrue(item.id, Files.isRegularFile(ASSETS.resolve(item.audioAsset)));
            assertFalse(item.id, item.text.contains("옵니다"));
            assertFalse(item.id, item.sources.isEmpty());
        }
        assertEquals("왜 집이 북쪽을 보고 있어요?", answers.items.get(0).question);
    }

    @Test(expected = IllegalArgumentException.class)
    public void simwoojangAnswersCannotBeLoadedForJeongneung() throws Exception {
        String json = new String(Files.readAllBytes(ASSETS.resolve(SuggestedAnswers.assetPath("SIMWOOJANG-01"))),
                StandardCharsets.UTF_8);
        SuggestedAnswers.parse(json, "JEONGNEUNG", "SIMWOOJANG-01");
    }
}
