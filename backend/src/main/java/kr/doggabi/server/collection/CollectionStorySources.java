package kr.doggabi.server.collection;

import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 해설 검수표의 공개 출처. AI 대화나 요약 생성 없이 이야기만 저장해도 조회한다. */
@Component
final class CollectionStorySources {
    private final Map<String, List<CollectionDtos.SourceView>> stories;

    CollectionStorySources(JsonMapper mapper) {
        try (var in = getClass().getResourceAsStream("/collection/story-sources.json")) {
            if (in == null) throw new IllegalStateException("Story sources are missing");
            var root = mapper.readTree(in);
            if (root.path("schemaVersion").asInt() != 1) throw new IllegalStateException("Unknown source schema");
            Map<String, List<CollectionDtos.SourceView>> loaded = new HashMap<>();
            for (var story : root.path("stories").properties()) {
                List<CollectionDtos.SourceView> sources = new ArrayList<>();
                for (var source : story.getValue()) {
                    String id = source.path("sourceId").asString();
                    String title = source.path("title").asString();
                    String url = source.path("url").asString();
                    URI uri = URI.create(url);
                    if (id.isBlank() || title.isBlank() || !"https".equals(uri.getScheme()) || uri.getHost() == null)
                        throw new IllegalStateException("Invalid story source");
                    sources.add(new CollectionDtos.SourceView(id, title, url));
                }
                loaded.put(story.getKey(), List.copyOf(sources));
            }
            stories = Map.copyOf(loaded);
        } catch (Exception e) {
            throw new IllegalStateException("Cannot load collection story sources", e);
        }
    }

    List<CollectionDtos.SourceView> forStory(String storyId) {
        // 다른 장소에 정릉 출처를 대신 붙이지 않는다.
        return stories.getOrDefault(storyId, List.of());
    }
}
