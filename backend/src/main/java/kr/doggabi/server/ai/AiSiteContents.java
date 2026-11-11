package kr.doggabi.server.ai;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Site ID → reviewed content directory; each worker request runs against exactly one site snapshot. */
final class AiSiteContents {
    private static final List<String> FILES = List.of("index", "corpus", "catalog", "manifest");
    private final Map<String, Map<String, String>> environments;
    private final List<JsonNode> manifests;

    private AiSiteContents(Map<String, Map<String, String>> environments, List<JsonNode> manifests) {
        this.environments = Map.copyOf(environments); this.manifests = List.copyOf(manifests);
    }

    static AiSiteContents none() { return new AiSiteContents(Map.of(), List.of()); }

    boolean configured() { return !environments.isEmpty(); }
    Map<String, Map<String, String>> environments() { return environments; }
    List<JsonNode> manifests() { return manifests; }

    /** Config file: {"JEONGNEUNG":"/abs/content/jeongneung", ...}; each directory holds content-info.json. */
    static AiSiteContents load(Path config, JsonMapper mapper) throws IOException {
        JsonNode root = mapper.readTree(Files.readString(config));
        if (!root.isObject() || root.isEmpty()) throw invalid("site content map is empty");
        Map<String, Map<String, String>> environments = new LinkedHashMap<>();
        List<JsonNode> manifests = new ArrayList<>();
        for (var entry : root.properties()) {
            String site = entry.getKey();
            AiSiteWording.of(site);
            Path dir = Path.of(entry.getValue().asString(""));
            if (!dir.isAbsolute() || !Files.isDirectory(dir)) throw invalid("content directory must be an existing absolute path");
            dir = dir.toRealPath();
            JsonNode info = mapper.readTree(Files.readString(dir.resolve("content-info.json")));
            String version = info.path("contentVersion").asString(""), story = info.path("storyId").asString("");
            if (!site.equals(info.path("siteId").asString("")) || version.isBlank() || story.isBlank())
                throw invalid("content-info does not match the configured site");
            Map<String, String> env = new LinkedHashMap<>();
            for (String kind : FILES) {
                Path file = dir.resolve(info.path("files").path(kind).asString("")).normalize();
                if (!file.startsWith(dir) || file.equals(dir) || !Files.isRegularFile(file))
                    throw invalid("content file is missing or outside its directory");
                env.put("RAG_" + kind.toUpperCase(Locale.ROOT) + "_PATH", file.toString());
            }
            JsonNode manifest = mapper.readTree(Files.readString(Path.of(env.get("RAG_MANIFEST_PATH"))));
            JsonNode stories = manifest.path("stories");
            if (!version.equals(manifest.path("version").asString("")) || stories.size() != 1
                    || !site.equals(stories.path(story).asString("")))
                throw invalid("manifest does not match content-info");
            env.put("RAG_CONTENT_VERSION", version);
            env.put("RAG_SITE_ID", site);
            env.put("RAG_STORY_ID", story);
            environments.put(site, env);
            manifests.add(manifest);
        }
        return new AiSiteContents(environments, manifests);
    }

    private static IllegalStateException invalid(String reason) {
        return new IllegalStateException("AI site content: " + reason);
    }
}
