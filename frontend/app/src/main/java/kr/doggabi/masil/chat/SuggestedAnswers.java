package kr.doggabi.masil.chat;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Reviewed answers for the story's suggested-question chips (assets/suggested/{storyId}.json).
 * A chip answer is shown without a server question, quota charge, receipt or report.
 */
public final class SuggestedAnswers {
    public static final int MAX_ITEMS = 10;

    public static final class Item {
        public final String id;
        public final String question;
        public final String text;
        public final List<AnswerSource> sources;
        public final String audioAsset;
        /** 번역본의 언어(en·zh-CN). 한국어 원본이면 null. */
        public final String language;

        Item(String id, String question, String text, List<AnswerSource> sources, String audioAsset) {
            this(id, question, text, sources, audioAsset, null);
        }

        Item(String id, String question, String text, List<AnswerSource> sources, String audioAsset, String language) {
            this.id = id; this.question = question; this.text = text;
            this.sources = sources; this.audioAsset = audioAsset; this.language = language;
        }

        public QuestionResult toResult(String clientRequestId) {
            return QuestionResult.suggested(clientRequestId, text, sources, audioAsset).inLanguage(language);
        }
    }

    public final List<Item> items;

    private SuggestedAnswers(List<Item> items) { this.items = Collections.unmodifiableList(items); }

    public static SuggestedAnswers empty() { return new SuggestedAnswers(new ArrayList<>()); }

    public static String assetPath(String storyId) {
        return "suggested/" + storyId.toLowerCase(Locale.ROOT) + ".json";
    }

    /** A missing or invalid file shows no chips rather than another story's answers. */
    public static SuggestedAnswers load(Context context, String siteId, String storyId) {
        try (InputStream in = context.getAssets().open(assetPath(storyId))) {
            SuggestedAnswers korean = parse(new String(readAll(in), StandardCharsets.UTF_8), siteId, storyId);
            return korean.translated(kr.doggabi.masil.site.LocalizedContent.tag(context),
                    kr.doggabi.masil.site.LocalizedContent.overlay(context, assetPath(storyId)),
                    phrase -> kr.doggabi.masil.site.LocalizedContent.phrase(context, phrase));
        } catch (IOException | JSONException | IllegalArgumentException e) {
            return empty();
        }
    }

    /**
     * 화면 언어의 질문·답으로 바꾼 목록. overlay는 {items: {id: {question, text}}}이며, 번역이 없는 항목은 한국어 그대로 둔다.
     * 번역본의 음성은 i18n/<언어>/ 아래 같은 경로에 있고, 파일이 없으면 재생할 때 서버의 인물 음성으로 읽는다.
     */
    SuggestedAnswers translated(String language, JSONObject overlay, java.util.function.UnaryOperator<String> phrase) {
        JSONObject texts = overlay == null ? null : overlay.optJSONObject("items");
        if (language == null || texts == null) return this;
        List<Item> out = new ArrayList<>();
        for (Item item : items) {
            JSONObject text = texts.optJSONObject(item.id);
            if (text == null || text.optString("question").isEmpty() || text.optString("text").isEmpty()) {
                out.add(item);
                continue;
            }
            List<AnswerSource> sources = new ArrayList<>();
            for (AnswerSource source : item.sources) {
                sources.add(new AnswerSource(phrase.apply(source.title), phrase.apply(source.publisher), source.url, source.excerpt));
            }
            out.add(new Item(item.id, text.optString("question"), text.optString("text"), Collections.unmodifiableList(sources),
                    "i18n/" + language + "/" + item.audioAsset, language));
        }
        return new SuggestedAnswers(out);
    }

    static SuggestedAnswers parse(String json, String siteId, String storyId) throws JSONException {
        JSONObject root = new JSONObject(json);
        if (root.getInt("schemaVersion") != 1 || !siteId.equals(root.getString("siteId"))
                || !storyId.equals(root.getString("storyId"))) {
            throw new IllegalArgumentException("Suggested answers belong to another story");
        }
        String audioPrefix = "suggested/" + storyId.toLowerCase(Locale.ROOT) + "/";
        JSONArray array = root.getJSONArray("items");
        if (array.length() < 1 || array.length() > MAX_ITEMS) throw new IllegalArgumentException("Invalid item count");
        List<Item> items = new ArrayList<>();
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < array.length(); i++) {
            JSONObject item = array.getJSONObject(i);
            String id = item.getString("id"), audio = item.getString("audio");
            if (!id.matches("[a-z0-9-]{1,40}") || ids.contains(id)
                    || !audio.equals(audioPrefix + id + ".wav")) {
                throw new IllegalArgumentException("Invalid suggested answer identity");
            }
            ids.add(id);
            JSONArray sourceArray = item.getJSONArray("sources");
            if (sourceArray.length() < 1) throw new IllegalArgumentException("Suggested answer without source");
            List<AnswerSource> sources = new ArrayList<>();
            for (int j = 0; j < sourceArray.length(); j++) {
                JSONObject source = sourceArray.getJSONObject(j);
                String url = source.getString("url");
                if (!url.startsWith("https://")) throw new IllegalArgumentException("Source must be https");
                sources.add(new AnswerSource(source.getString("title"), source.getString("publisher"), url,
                        source.optString("excerpt", "")));
            }
            items.add(new Item(id, nonBlank(item.getString("question")), nonBlank(item.getString("text")),
                    Collections.unmodifiableList(sources), audio));
        }
        return new SuggestedAnswers(items);
    }

    public Item find(String id) {
        for (Item item : items) if (item.id.equals(id)) return item;
        return null;
    }

    /**
     * 사용자가 확인하고 보낸 문장이 추천 질문과 같은지(공백 정리 후 완전 일치). 같으면 그 검수 답변을 쓰고,
     * 한 글자라도 고쳤으면 null을 돌려 일반 AI 질문으로 보낸다.
     */
    public Item findByQuestion(String text) {
        String normalized = QuestionController.normalize(text);
        if (normalized.isEmpty()) return null;
        for (Item item : items) if (QuestionController.normalize(item.question).equals(normalized)) return item;
        return null;
    }

    private static String nonBlank(String value) {
        if (value.trim().isEmpty()) throw new IllegalArgumentException("Blank suggested text");
        return value;
    }

    public static byte[] readAll(InputStream in) throws IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buffer = new byte[16384];
        for (int n; (n = in.read(buffer)) != -1; ) out.write(buffer, 0, n);
        return out.toByteArray();
    }
}
