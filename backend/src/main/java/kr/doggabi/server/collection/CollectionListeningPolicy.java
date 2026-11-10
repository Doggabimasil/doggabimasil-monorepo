package kr.doggabi.server.collection;

import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** 정릉 기본 해설과 주제별 6편을 순서대로 이어 붙인 고정 청취 타임라인. */
@Component
final class CollectionListeningPolicy {
    private final String storyId;
    private final long totalDurationMs;

    CollectionListeningPolicy(JsonMapper mapper) {
        try (var in = getClass().getResourceAsStream("/collection/jeongneung-listening-bundle.json")) {
            if (in == null) throw new IllegalStateException("Listening bundle is missing");
            JsonNode root = mapper.readTree(in);
            storyId = root.path("storyId").asString();
            totalDurationMs = root.path("totalDurationMs").asLong();
            long offset = 0;
            var ids = new java.util.HashSet<String>();
            for (JsonNode track : root.path("tracks")) {
                long duration = track.path("durationMs").asLong();
                if (!ids.add(track.path("trackId").asString()) || duration <= 0
                        || track.path("offsetMs").asLong(-1) != offset) {
                    throw new IllegalStateException("Invalid listening timeline");
                }
                offset = Math.addExact(offset, duration);
            }
            if (!"JEONGNEUNG-01".equals(storyId) || ids.size() != 7 || offset != totalDurationMs)
                throw new IllegalStateException("Incomplete listening bundle");
        } catch (Exception e) {
            throw new IllegalStateException("Cannot load collection listening policy", e);
        }
    }

    void requireCurrentDuration(String requestedStoryId, Long durationMs) {
        // 다른 장소는 해당 콘텐츠가 준비되기 전까지 기존 계약을 유지한다.
        if (storyId.equals(requestedStoryId) && (durationMs == null || durationMs != totalDurationMs)) {
            throw CollectionErrors.notEligible();
        }
    }

    long totalDurationMs() { return totalDurationMs; }
}
