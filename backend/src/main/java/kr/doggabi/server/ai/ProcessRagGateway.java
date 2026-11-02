package kr.doggabi.server.ai;

import java.nio.file.*;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.*;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** One bounded stdin/stdout JSON exchange. No shell, user text in argv, or stderr logging. */
final class ProcessRagGateway implements RagGateway {
    private final Path python, script;
    private final JsonMapper mapper;
    private final boolean contextSupported;
    ProcessRagGateway(String python, String script, JsonMapper mapper) {
        this(python,script,mapper,false);
    }
    ProcessRagGateway(String python,String script,JsonMapper mapper,boolean contextSupported) {
        this.python = Path.of(python); this.script = Path.of(script); this.mapper = mapper;
        this.contextSupported=contextSupported;
        if (!this.python.isAbsolute() || !Files.isExecutable(this.python)
                || !this.script.isAbsolute() || !Files.isRegularFile(this.script))
            throw new IllegalStateException("RAG executable/script paths must be existing absolute paths");
    }
    @Override public boolean ready() { return true; }
    @Override public boolean supportsContext() { return contextSupported; }
    @Override public Execution execute(Input in) throws Exception {
        long remaining = Duration.between(Instant.now(), in.deadline()).toMillis();
        if (remaining <= 0) throw new AiException(504,"AI_TIMEOUT");
        ProcessBuilder builder = new ProcessBuilder(python.toString(),script.toString());
        builder.redirectError(ProcessBuilder.Redirect.DISCARD);
        builder.environment().remove("AI_DEMO_TOKEN");
        builder.environment().remove("AI_REQUEST_HMAC_KEY");
        builder.environment().put("PYTHONDONTWRITEBYTECODE","1");
        Process process = builder.start();
        ExecutorService reader = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r,"ai-worker-output"); t.setDaemon(true); return t;
        });
        Future<byte[]> output = reader.submit(() -> {
            byte[] bytes = process.getInputStream().readNBytes(131073);
            if (bytes.length > 131072) { kill(process); throw new AiException(502,"AI_SOURCE_VALIDATION_FAILED"); }
            return bytes;
        });
        try {
            byte[] input = mapper.writeValueAsBytes(Map.of("protocolVersion",1,"requestId",in.requestId(),
                    "siteId",in.siteId(),"storyId",in.storyId(),"question",in.question(),
                    "recentTurns",in.recentTurns(),"deadlineAt",AiTypes.time(in.deadline())));
            process.getOutputStream().write(input); process.getOutputStream().close();
            if (!process.waitFor(remaining,TimeUnit.MILLISECONDS)) throw new AiException(504,"AI_TIMEOUT");
            if (process.exitValue() != 0) throw new AiException(502,"AI_PROVIDER_FAILED");
            JsonNode envelope;
            try {
                envelope = mapper.readerFor(JsonNode.class)
                        .with(tools.jackson.databind.DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                        .readValue(output.get(500,TimeUnit.MILLISECONDS));
                AiJson.fields(envelope,Set.of("protocolVersion","result","error","usage"));
                if (envelope.path("protocolVersion").asInt(-1) != 1) throw new IllegalArgumentException();
                JsonNode usage = envelope.path("usage");
                String error=null;
                if(envelope.hasNonNull("error")) {
                    error=envelope.path("error").asString();
                    if(!Set.of("AI_TIMEOUT","AI_PROVIDER_FAILED","AI_SOURCE_VALIDATION_FAILED","AI_CONTEXT_UNAVAILABLE").contains(error)
                            || envelope.hasNonNull("result")) throw new IllegalArgumentException();
                }
                return new Execution(envelope.path("result"), count(usage,"generationCalls"),
                        count(usage,"embeddingCalls"), tokens(usage),error);
            } catch (RuntimeException e) { throw new AiException(502,"AI_SOURCE_VALIDATION_FAILED"); }
        } finally {
            kill(process); output.cancel(true); reader.shutdownNow();
        }
    }
    private static Integer count(JsonNode usage,String key) {
        JsonNode n = usage.get(key);
        if (n == null || n.isNull()) return null;
        if (!n.isInt() || n.asInt() < 0 || n.asInt() > 100) throw new IllegalArgumentException();
        return n.asInt();
    }
    private static Long tokens(JsonNode usage) {
        JsonNode n=usage.get("totalTokens");
        if(n==null || n.isNull()) return null;
        if(!n.isIntegralNumber() || n.asLong()<0) throw new IllegalArgumentException();
        return n.asLong();
    }
    private static void kill(Process process) {
        process.descendants().forEach(p -> { if(p.isAlive()) p.destroyForcibly(); });
        if(process.isAlive()) process.destroyForcibly();
    }
}
