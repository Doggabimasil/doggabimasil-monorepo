package kr.doggabi.server.ai;

import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.env.MockEnvironment;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.*;

class AiMultiSiteTests {
    @TempDir Path dir;
    final JsonMapper mapper = JsonMapper.builder().build();

    private Path site(String site, String story, String version) throws Exception {
        Path root = Files.createDirectories(dir.resolve(site.toLowerCase(Locale.ROOT)));
        for (String file : List.of("index.sqlite3", "corpus.json", "catalog.json")) Files.writeString(root.resolve(file), "{}");
        Files.writeString(root.resolve("manifest.json"), mapper.writeValueAsString(Map.of(
                "version", version, "approvedForProduction", false, "stories", Map.of(story, site),
                "sources", Map.of(), "chunks", Map.of())));
        Files.writeString(root.resolve("content-info.json"), mapper.writeValueAsString(Map.of(
                "contentVersion", version, "siteId", site, "storyId", story, "files", Map.of(
                        "index", "index.sqlite3", "corpus", "corpus.json", "catalog", "catalog.json", "manifest", "manifest.json"))));
        return root;
    }

    private Path config(Map<String, Path> sites) throws Exception {
        Map<String, String> paths = new LinkedHashMap<>();
        sites.forEach((site, path) -> paths.put(site, path.toString()));
        return Files.writeString(dir.resolve("sites.json"), mapper.writeValueAsString(paths));
    }

    @Test void eachSiteGetsItsOwnWorkerSnapshotAndCatalogVersion() throws Exception {
        var sites = AiSiteContents.load(config(Map.of(
                "JEONGNEUNG", site("JEONGNEUNG", "JEONGNEUNG-01", "j-v1"),
                "UIREUNG", site("UIREUNG", "UIREUNG-01", "u-v1"))), mapper);
        assertThat(sites.environments().get("UIREUNG"))
                .containsEntry("RAG_SITE_ID", "UIREUNG").containsEntry("RAG_STORY_ID", "UIREUNG-01")
                .containsEntry("RAG_CONTENT_VERSION", "u-v1")
                .hasEntrySatisfying("RAG_INDEX_PATH", path -> assertThat(path).contains("uireung"));
        var catalog = new AiEvidenceCatalog(sites.manifests(), true);
        assertThat(catalog.available("UIREUNG", "UIREUNG-01")).isTrue();
        assertThat(catalog.available("JEONGNEUNG", "UIREUNG-01")).isFalse();
        assertThat(catalog.available("SIMWOOJANG", "SIMWOOJANG-01")).isFalse();
        assertThat(catalog.currentVersion("UIREUNG", "UIREUNG-01", "u-v1")).isTrue();
        assertThat(catalog.currentVersion("UIREUNG", "UIREUNG-01", "j-v1")).isFalse();
        assertThat(new AiEvidenceCatalog(sites.manifests(), false).available("UIREUNG", "UIREUNG-01")).isFalse();
    }

    @Test void mismatchedOrEscapingContentIsRejectedAtStartup() throws Exception {
        Path uireung = site("UIREUNG", "UIREUNG-01", "u-v1");
        assertThatThrownBy(() -> AiSiteContents.load(config(Map.of("SIMWOOJANG", uireung)), mapper))
                .isInstanceOf(IllegalStateException.class);
        Path escaping = site("SIMWOOJANG", "SIMWOOJANG-01", "s-v1");
        Files.writeString(escaping.resolve("content-info.json"), mapper.writeValueAsString(Map.of(
                "contentVersion", "s-v1", "siteId", "SIMWOOJANG", "storyId", "SIMWOOJANG-01", "files", Map.of(
                        "index", "../uireung/index.sqlite3", "corpus", "corpus.json", "catalog", "catalog.json", "manifest", "manifest.json"))));
        assertThatThrownBy(() -> AiSiteContents.load(config(Map.of("SIMWOOJANG", escaping)), mapper))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> AiSiteContents.load(config(Map.of("GYEONGBOKGUNG", uireung)), mapper))
                .isInstanceOf(IllegalArgumentException.class);
        JsonNode first = mapper.readTree(Files.readString(uireung.resolve("manifest.json")));
        assertThatThrownBy(() -> new AiEvidenceCatalog(List.of(first, first.deepCopy()), true))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test void singleSiteManifestAndSiteMapCannotBeMixed() throws Exception {
        var env = new MockEnvironment().withProperty("doggabi.ai.rag.sites",
                config(Map.of("UIREUNG", site("UIREUNG", "UIREUNG-01", "u-v1"))).toString())
                .withProperty("doggabi.ai.rag.manifest", "/tmp/manifest.json");
        assertThatThrownBy(() -> new AiConfiguration().aiSiteContents(env, mapper)).isInstanceOf(IllegalStateException.class);
        assertThat(new AiConfiguration().aiSiteContents(new MockEnvironment(), mapper).configured()).isFalse();
    }

    @Test void limitationWordingFollowsTheSiteStoryteller() throws Exception {
        Path uireung = site("UIREUNG", "UIREUNG-01", "u-v1"), simwoojang = site("SIMWOOJANG", "SIMWOOJANG-01", "s-v1");
        var catalog = new AiEvidenceCatalog(AiSiteContents.load(config(Map.of("UIREUNG", uireung, "SIMWOOJANG", simwoojang)), mapper).manifests(), true);
        for (var expected : Map.of("UIREUNG", List.of("UIREUNG-01", "u-v1", "확인할 수 없소."),
                "SIMWOOJANG", List.of("SIMWOOJANG-01", "s-v1", "확인할 수 없습니다.")).entrySet()) {
            var answer = mapper.readTree(mapper.writeValueAsString(Map.of("status", "INSUFFICIENT_EVIDENCE",
                    "contentVersion", expected.getValue().get(1), "retrievedChunkIds", List.of(),
                    "sentences", List.of(Map.of("kind", "limitation", "text", "모델 문장.")))));
            assertThat(catalog.validate(expected.getKey(), expected.getValue().get(0), answer).text())
                    .endsWith(expected.getValue().get(2)).doesNotContain("사옵니다");
        }
    }

    @Test void workerReceivesOnlyTheRequestedSiteEnvironmentAndTheServerGenerationOrder() throws Exception {
        var guard = new AiProviderGuard("gemini", new AiProviderGuard.Limits(10, 100, 1,
                java.time.Duration.ofMinutes(1), java.time.Duration.ofMinutes(1)), java.time.Clock.systemUTC());
        guard.record(mapper.readTree("[{\"stage\":\"answer\",\"provider\":\"gemini\",\"httpStatus\":503,\"outcome\":\"api_failed\"}]"));
        Path source = dir.resolve("Worker.java");
        Files.writeString(source, "class Worker { public static void main(String[] a) throws Exception { System.in.readAllBytes();"
                + "if(!\"UIREUNG\".equals(System.getenv(\"RAG_SITE_ID\")))System.exit(9);"
                + "if(!\"fallback-first\".equals(System.getenv(\"RAG_GENERATION_ORDER\")))System.exit(10);"
                + "System.out.print(\"{\\\"protocolVersion\\\":1,\\\"result\\\":null,\\\"error\\\":\\\"AI_PROVIDER_FAILED\\\",\\\"usage\\\":{}}\"); } }");
        var gateway = new ProcessRagGateway(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                source.toString(), mapper, false, Map.of("UIREUNG", Map.of("RAG_SITE_ID", "UIREUNG")), guard);
        var uireung = new RagGateway.Input(UUID.randomUUID().toString(), "UIREUNG", "UIREUNG-01", "질문", List.of(),
                Instant.now().plusSeconds(15));
        assertThat(gateway.execute(uireung).errorCode()).isEqualTo("AI_PROVIDER_FAILED");
        var other = new RagGateway.Input(UUID.randomUUID().toString(), "SIMWOOJANG", "SIMWOOJANG-01", "질문", List.of(),
                Instant.now().plusSeconds(15));
        assertThatThrownBy(() -> gateway.execute(other))
                .isInstanceOfSatisfying(AiException.class, e -> assertThat(e.code).isEqualTo("AI_CONTENT_NOT_READY"));
    }
}
