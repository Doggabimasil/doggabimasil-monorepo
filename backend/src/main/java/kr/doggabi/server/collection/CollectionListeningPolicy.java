package kr.doggabi.server.collection;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 장소별 기본 해설과 주제별 6편을 순서대로 이어 붙인 고정 청취 타임라인(정릉·의릉·심우장).
 * 묶음은 frontend/narration/build_listening_bundle.py가 앱 자산과 같은 내용으로 만든다.
 */
@Component
final class CollectionListeningPolicy {
    /** 묶음 파일 이름(소문자 siteId). storyId는 대문자 siteId + "-01"이다. */
    static final List<String> SITES = List.of("jeongneung", "uireung", "simwoojang");
    private static final int TRACKS_PER_BUNDLE = 7;

    /** 한국어 묶음 외에 해설 음원이 따로 있는 언어. 묶음 파일은 collection/i18n/<언어>/ 아래에 둔다. */
    static final List<String> AUDIO_LANGUAGES = List.of("en", "zh-CN");

    private final Map<String, java.util.Set<Long>> totalDurationsByStory;

    CollectionListeningPolicy(JsonMapper mapper) {
        var loaded = new LinkedHashMap<String, java.util.Set<Long>>();
        var folders = new java.util.ArrayList<String>(List.of(""));
        for (String language : AUDIO_LANGUAGES) folders.add("i18n/" + language + "/");
        for (String folder : folders) for (String site : SITES) {
            String resource = "/collection/" + folder + site + "-listening-bundle.json";
            try (var in = getClass().getResourceAsStream(resource)) {
                if (in == null) {
                    // 한국어 묶음은 반드시 있어야 하고, 다른 언어는 음원을 넣은 언어만 있다.
                    if (folder.isEmpty()) throw new IllegalStateException("Listening bundle is missing: " + resource);
                    continue;
                }
                JsonNode root = mapper.readTree(in);
                String storyId = root.path("storyId").asString();
                long totalDurationMs = root.path("totalDurationMs").asLong();
                long offset = 0;
                var ids = new java.util.HashSet<String>();
                for (JsonNode track : root.path("tracks")) {
                    long duration = track.path("durationMs").asLong();
                    if (!ids.add(track.path("trackId").asString()) || duration <= 0
                            || track.path("offsetMs").asLong(-1) != offset) {
                        throw new IllegalStateException("Invalid listening timeline: " + resource);
                    }
                    offset = Math.addExact(offset, duration);
                }
                if (!(site.toUpperCase(Locale.ROOT) + "-01").equals(storyId) || ids.size() != TRACKS_PER_BUNDLE
                        || offset != totalDurationMs)
                    throw new IllegalStateException("Incomplete listening bundle: " + resource);
                loaded.computeIfAbsent(storyId, key -> new java.util.LinkedHashSet<>()).add(totalDurationMs);
            } catch (IllegalStateException invalid) {
                throw invalid;
            } catch (Exception e) {
                throw new IllegalStateException("Cannot load collection listening policy", e);
            }
        }
        var totals = new LinkedHashMap<String, java.util.Set<Long>>();
        loaded.forEach((storyId, values) -> totals.put(storyId, java.util.Set.copyOf(values)));
        totalDurationsByStory = Map.copyOf(totals);
    }

    /**
     * 묶음이 있는 이야기는 앱이 같은 묶음 전체 길이로 보낸 청취 기록만 받는다.
     * 해설 음원은 언어마다 길이가 달라서, 그 이야기의 어느 언어 묶음이든 전체 길이가 같으면 받는다.
     */
    void requireCurrentDuration(String requestedStoryId, Long durationMs) {
        java.util.Set<Long> totals = totalDurationsByStory.get(requestedStoryId);
        if (totals != null && (durationMs == null || !totals.contains(durationMs))) {
            throw CollectionErrors.notEligible();
        }
    }
}
