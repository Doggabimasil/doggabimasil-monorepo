package kr.doggabi.server.ai;

import java.net.URI;
import java.util.*;
import tools.jackson.databind.JsonNode;
import static kr.doggabi.server.ai.AiTypes.*;

/** Public source metadata and quotations come exclusively from the operator-reviewed manifest. */
final class AiEvidenceCatalog {
    /** One reviewed manifest per site; each story resolves to exactly one manifest. */
    private final Map<String, JsonNode> manifestsByStory = new HashMap<>();
    private final boolean allowExperimental;
    AiEvidenceCatalog(JsonNode manifest, boolean allowExperimental) {
        this(manifest == null ? List.of() : List.of(manifest), allowExperimental);
    }
    AiEvidenceCatalog(List<JsonNode> manifests, boolean allowExperimental) {
        this.allowExperimental = allowExperimental;
        for (JsonNode manifest : manifests)
            for (var story : manifest.path("stories").properties())
                if (manifestsByStory.putIfAbsent(story.getKey(), manifest) != null)
                    throw new IllegalStateException("A story is mapped by more than one content manifest");
    }
    private JsonNode manifest(String site, String story) {
        JsonNode manifest = manifestsByStory.get(story);
        return manifest != null && site.equals(manifest.path("stories").path(story).asString("")) ? manifest : null;
    }
    boolean available(String site, String story) {
        JsonNode manifest = manifest(site, story);
        return manifest != null && (allowExperimental || manifest.path("approvedForProduction").asBoolean(false));
    }
    boolean currentVersion(String site, String story, String version) {
        JsonNode manifest = manifest(site, story);
        return manifest != null && version.equals(manifest.path("version").asString());
    }
    record Fact(String text,List<Source> sources) {}
    List<Fact> facts(String site,String story,JsonNode answer) {
        List<Fact> facts=new ArrayList<>();
        for(JsonNode sentence:answer.path("sentences")) {
            if(!"fact".equals(sentence.path("kind").asString()))continue;
            var one=answer.deepCopy();
            ((tools.jackson.databind.node.ObjectNode)one).put("status","ANSWERED");
            var array=((tools.jackson.databind.node.ObjectNode)one).putArray("sentences");
            array.add(sentence);
            Result verified=validate(site,story,one);
            facts.add(new Fact(verified.text(),verified.sources()));
        }
        return List.copyOf(facts);
    }
    Result validate(String site, String story, JsonNode answer) {
        try {
            if (!available(site, story)) throw new IllegalArgumentException();
            JsonNode manifest = manifest(site, story);
            AiJson.fields(answer, Set.of("status","sentences","contentVersion","retrievedChunkIds","language","sourceQuestion","sourceAnswer"));
            String language = answer.has("language") ? AiJson.text(answer, "language", 8) : "ko";
            if (!LANGUAGES.contains(language)) throw new IllegalArgumentException();
            // A rendered answer always carries its Korean source; a Korean answer never does.
            if ("ko".equals(language)) {
                if (answer.has("sourceQuestion") || answer.has("sourceAnswer")) throw new IllegalArgumentException();
            } else {
                AiJson.text(answer, "sourceQuestion", 6000);
                AiJson.text(answer, "sourceAnswer", 6000);
            }
            AiSiteWording wording = AiSiteWording.of(site, language);
            String version = AiJson.text(answer, "contentVersion", 200);
            if (!version.equals(manifest.path("version").asString())) throw new IllegalArgumentException();
            Status status = Status.valueOf(AiJson.text(answer, "status", 40));
            JsonNode retrievedNodes=answer.path("retrievedChunkIds");
            if(!retrievedNodes.isArray() || retrievedNodes.size()>4)throw new IllegalArgumentException();
            Set<String> retrieved=new HashSet<>();
            for(JsonNode node:retrievedNodes) {
                if(!node.isString() || !retrieved.add(node.asString()))throw new IllegalArgumentException();
                JsonNode chunk=manifest.path("chunks").path(node.asString());
                if(!site.equals(chunk.path("siteId").asString()) || !story.equals(chunk.path("storyId").asString()))
                    throw new IllegalArgumentException();
            }
            JsonNode sentences = answer.path("sentences");
            if (!sentences.isArray() || sentences.size() < 1 || sentences.size() > 3) throw new IllegalArgumentException();
            List<String> texts = new ArrayList<>();
            Map<String, Set<String>> chunksBySource = new LinkedHashMap<>();
            Map<String, Set<String>> quotesBySource = new LinkedHashMap<>();
            int facts = 0, limits = 0, generals = 0;
            for (JsonNode sentence : sentences) {
                String kind = AiJson.text(sentence, "kind", 20);
                String text = AiJson.text(sentence, "text", 1500);
                if (text.contains("\n") || text.matches("(?s).*?[.!?。！？]\\s+\\S.*")) throw new IllegalArgumentException();
                if ("fact".equals(kind)) {
                    AiJson.fields(sentence, Set.of("kind","text","evidence"));
                    facts++;
                    JsonNode evidence = sentence.path("evidence");
                    if (!evidence.isArray() || evidence.isEmpty() || evidence.size() > 10) throw new IllegalArgumentException();
                    for (JsonNode ref : evidence) {
                        AiJson.fields(ref, Set.of("chunkId","anchorId"));
                        String cid = AiJson.text(ref,"chunkId",200), aid = AiJson.text(ref,"anchorId",200);
                        if(!retrieved.contains(cid))throw new IllegalArgumentException();
                        JsonNode chunk = manifest.path("chunks").path(cid);
                        JsonNode anchor = chunk.path("anchors").path(aid);
                        if (!site.equals(chunk.path("siteId").asString()) || !story.equals(chunk.path("storyId").asString())
                                || !anchor.isObject() || !anchor.path("sourceIds").isArray() || anchor.path("sourceIds").isEmpty())
                            throw new IllegalArgumentException();
                        String quote = AiJson.text(anchor,"text",3000);
                        for (JsonNode sidNode : anchor.path("sourceIds")) {
                            String sid = sidNode.asString();
                            JsonNode source = manifest.path("sources").path(sid);
                            if (!source.isObject()) throw new IllegalArgumentException();
                            URI uri = URI.create(AiJson.text(source,"url",2000));
                            if (!"https".equals(uri.getScheme()) || uri.getHost() == null) throw new IllegalArgumentException();
                            chunksBySource.computeIfAbsent(sid,k->new LinkedHashSet<>()).add(cid);
                            quotesBySource.computeIfAbsent(sid,k->new LinkedHashSet<>()).add(quote);
                        }
                    }
                    texts.add(text);
                } else if ("general".equals(kind)) {
                    // Open-answer policy: persona sentence without reviewed evidence; shown as is, never as a source.
                    AiJson.fields(sentence, Set.of("kind","text"));
                    generals++;
                    texts.add(text);
                } else if ("limitation".equals(kind)) {
                    AiJson.fields(sentence, Set.of("kind","text"));
                    limits++;
                    texts.add(switch (status) {
                        case REFUSED -> wording.refused();
                        case NEEDS_CLARIFICATION -> wording.clarification();
                        default -> wording.unavailable();
                    });
                } else throw new IllegalArgumentException();
            }
            if (status == Status.ANSWERED && (facts + generals < 1 || limits != 0)
                    || status == Status.PARTIAL && (facts < 1 || limits < 1 || generals != 0)
                    || !Set.of(Status.ANSWERED,Status.PARTIAL).contains(status) && (facts != 0 || generals != 0 || limits < 1))
                throw new IllegalArgumentException();
            List<Source> sources = new ArrayList<>();
            for (var e : chunksBySource.entrySet()) {
                JsonNode source = manifest.path("sources").path(e.getKey());
                sources.add(new Source(e.getKey(), List.copyOf(e.getValue()), AiJson.text(source,"title",500),
                        AiJson.text(source,"publisher",500), AiJson.text(source,"url",2000),
                        String.join("\n", quotesBySource.get(e.getKey()))));
            }
            boolean eligible = status == Status.ANSWERED || status == Status.PARTIAL;
            // Collection summaries quote only reviewed facts, so an all-general answer offers none.
            // Chinese sentences follow one another without a space.
            return new Result(UUID.randomUUID().toString(), status, String.join("zh-CN".equals(language) ? "" : " ",texts),
                    sources, eligible, eligible && facts > 0, version, language);
        } catch (RuntimeException invalid) {
            throw new AiException(502,"AI_SOURCE_VALIDATION_FAILED");
        }
    }
}
