package kr.doggabi.masil.chat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import org.json.JSONObject;
import org.junit.Test;

public class SuggestedAnswersTest {
    private static final Path ASSETS = Paths.get("src", "main", "assets");

    private static String bundled() throws Exception {
        return new String(Files.readAllBytes(ASSETS.resolve(SuggestedAnswers.assetPath("JEONGNEUNG-01"))),
                StandardCharsets.UTF_8);
    }

    @Test
    public void bundledJeongneungChipsHaveSourcesAndRecordedVoice() throws Exception {
        SuggestedAnswers answers = SuggestedAnswers.parse(bundled(), "JEONGNEUNG", "JEONGNEUNG-01");
        assertEquals(4, answers.items.size());
        for (SuggestedAnswers.Item item : answers.items) {
            assertFalse(item.sources.isEmpty());
            assertTrue(item.audioAsset, Files.size(ASSETS.resolve(item.audioAsset)) > 1024);
            for (AnswerSource source : item.sources) assertTrue(source.url.startsWith("https://"));
        }
    }

    @Test
    public void sentTextMatchesSuggestionOnlyWhenUnchanged() throws Exception {
        SuggestedAnswers answers = SuggestedAnswers.parse(bundled(), "JEONGNEUNG", "JEONGNEUNG-01");
        SuggestedAnswers.Item first = answers.items.get(0);
        assertEquals(first.id, answers.findByQuestion(first.question).id);
        assertEquals(first.id, answers.findByQuestion("  " + first.question.replace(" ", "  ") + " ").id);
        assertNull(answers.findByQuestion(first.question + " 자세히"));
        assertNull(answers.findByQuestion(""));
        assertNull(SuggestedAnswers.empty().findByQuestion(first.question));
    }

    @Test
    public void chipResultIsLocalAndNeverReceiptedOrReported() throws Exception {
        SuggestedAnswers.Item item = SuggestedAnswers.parse(bundled(), "JEONGNEUNG", "JEONGNEUNG-01").items.get(0);
        QuestionResult result = item.toResult("chip-1");
        assertTrue(result.isSuggested());
        assertTrue(result.status.hasAnswer());
        assertTrue(result.voiceEligible);
        assertFalse(result.needsReceipt());
        assertNull(result.answerId);
        assertFalse(QuestionResult.of("x", AnswerStatus.FAILED, null).isSuggested());

        ConversationLog log = new ConversationLog(() -> 0L);
        log.addCompleted(item.question, result);
        log.addCompleted("다음", item.toResult("chip-2"));
        assertEquals(item.question, log.previous().get(0).question);
        assertEquals(result, log.previous().get(0).result);
    }

    @Test
    public void anotherStoryOrUnsafeEntryIsRejected() throws Exception {
        String json = bundled();
        assertThrows(IllegalArgumentException.class, () -> SuggestedAnswers.parse(json, "UIREUNG", "JEONGNEUNG-01"));
        assertThrows(IllegalArgumentException.class, () -> SuggestedAnswers.parse(json, "JEONGNEUNG", "UIREUNG-01"));

        JSONObject http = new JSONObject(json);
        http.getJSONArray("items").getJSONObject(0).getJSONArray("sources").getJSONObject(0).put("url", "http://example.org");
        assertThrows(IllegalArgumentException.class, () -> SuggestedAnswers.parse(http.toString(), "JEONGNEUNG", "JEONGNEUNG-01"));

        JSONObject audio = new JSONObject(json);
        audio.getJSONArray("items").getJSONObject(0).put("audio", "narration/jeongneung_01.wav");
        assertThrows(IllegalArgumentException.class, () -> SuggestedAnswers.parse(audio.toString(), "JEONGNEUNG", "JEONGNEUNG-01"));

        JSONObject unsourced = new JSONObject(json);
        unsourced.getJSONArray("items").getJSONObject(0).put("sources", new org.json.JSONArray());
        assertThrows(IllegalArgumentException.class, () -> SuggestedAnswers.parse(unsourced.toString(), "JEONGNEUNG", "JEONGNEUNG-01"));
    }
}
