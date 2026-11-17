package kr.doggabi.masil.chat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/** 의릉 추천 질문은 예상 질문 Q1~Q8이고, 답변마다 경종 목소리 파일과 출처가 있다. */
public class UireungSuggestedAnswersTest {

    private static final Path ASSETS = Paths.get("src/main/assets");

    private static String json() throws Exception {
        return new String(Files.readAllBytes(ASSETS.resolve(SuggestedAnswers.assetPath("UIREUNG-01"))),
                StandardCharsets.UTF_8);
    }

    @Test
    public void uireungAnswersHaveVoiceFilesAndSources() throws Exception {
        SuggestedAnswers answers = SuggestedAnswers.parse(json(), "UIREUNG", "UIREUNG-01");
        assertEquals(8, answers.items.size());
        for (SuggestedAnswers.Item item : answers.items) {
            assertTrue(item.id, item.id.startsWith("ur-"));
            assertTrue(item.id, Files.isRegularFile(ASSETS.resolve(item.audioAsset)));
            assertFalse(item.id, item.sources.isEmpty());
            assertFalse(item.id, item.text.contains("독살"));
        }
        assertEquals("의릉에는 누가 잠들어 있어?", answers.items.get(0).question);
    }

    @Test(expected = IllegalArgumentException.class)
    public void uireungAnswersCannotBeLoadedForSimwoojang() throws Exception {
        SuggestedAnswers.parse(json(), "SIMWOOJANG", "UIREUNG-01");
    }
}
