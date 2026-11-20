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
    // Bundles shipped before the persona audio update (#176). Remove when those apps are retired.
    private static final Map<String, Long> PRE_PERSONA_DURATIONS = Map.of(
            "JEONGNEUNG-01", 953_000L,
            "UIREUNG-01", 837_600L,
            "SIMWOOJANG-01", 977_040L);

    private final Map<String, Long> totalDurationsByStory;

    CollectionListeningPolicy(JsonMapper mapper) {
        var loaded = new LinkedHashMap<String, Long>();
        for (String site : SITES) {
            String resource = "/collection/" + site + "-listening-bundle.json";
            try (var in = getClass().getResourceAsStream(resource)) {
                if (in == null) throw new IllegalStateException("Listening bundle is missing: " + resource);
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
                loaded.put(storyId, totalDurationMs);
            } catch (IllegalStateException invalid) {
                throw invalid;
            } catch (Exception e) {
                throw new IllegalStateException("Cannot load collection listening policy", e);
            }
        }
        totalDurationsByStory = Map.copyOf(loaded);
    }

    /** Accepts the complete timeline of either supported app generation. */
    void requireSupportedDuration(String requestedStoryId, Long durationMs) {
        Long current = totalDurationsByStory.get(requestedStoryId);
        if (current != null && !current.equals(durationMs)
                && !java.util.Objects.equals(PRE_PERSONA_DURATIONS.get(requestedStoryId), durationMs)) {
            throw CollectionErrors.notEligible();
        }
    }

    long totalDurationMs(String storyId) {
        Long total = totalDurationsByStory.get(storyId);
        if (total == null) throw new IllegalArgumentException("No listening bundle: " + storyId);
        return total;
    }
}
