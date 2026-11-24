package kr.doggabi.server.ai;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import tools.jackson.databind.JsonNode;

final class AiJson {
    private AiJson() {}
    static void fields(JsonNode n, Set<String> allowed) {
        if (n == null || !n.isObject()) throw new AiException(400, "AI_INVALID_QUESTION");
        for (String key : n.propertyNames()) if (!allowed.contains(key)) throw new AiException(400, "AI_INVALID_QUESTION");
    }
    static String text(JsonNode n, String key, int max) {
        JsonNode v = n.get(key);
        if (v == null || !v.isString() || v.asString().isBlank() || v.asString().length() > max)
            throw new AiException(400, "AI_INVALID_QUESTION");
        return v.asString();
    }
    static String uuid(JsonNode n, String key) { return uuid(text(n, key, 36)); }
    static String uuid(String text) {
        try {
            String value = UUID.fromString(text).toString();
            if (!value.equalsIgnoreCase(text)) throw new IllegalArgumentException();
            return value;
        } catch (RuntimeException e) { throw new AiException(400, "AI_INVALID_QUESTION"); }
    }
    /** Absent means Korean; any other value must be a supported answer language. */
    static String language(JsonNode n) {
        if (!n.has("language")) return "ko";
        String value = text(n, "language", 8);
        if (!AiTypes.LANGUAGES.contains(value)) throw new AiException(400, "AI_INVALID_QUESTION");
        return value;
    }
    static String normalize(String question) {
        String value = question.replaceAll("(?U)\\s+", " ").strip();
        int count = value.codePointCount(0, value.length());
        if (count < 1 || count > 500) throw new AiException(400, "AI_INVALID_QUESTION");
        if (value.codePoints().anyMatch(c -> Character.isISOControl(c))) throw new AiException(400, "AI_INVALID_QUESTION");
        return value;
    }
    static List<String> answerIds(JsonNode node, int limit) {
        if (node == null) return List.of();
        if (!node.isArray() || node.size() > limit) throw new AiException(400, "AI_CONTEXT_MISMATCH");
        var ids = new java.util.ArrayList<String>();
        for (JsonNode n : node) {
            fields(n, Set.of("answerId"));
            ids.add(uuid(n, "answerId"));
        }
        if (new HashSet<>(ids).size() != ids.size()) throw new AiException(400, "AI_CONTEXT_MISMATCH");
        return List.copyOf(ids);
    }
}
