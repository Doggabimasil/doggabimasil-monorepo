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
    private static final org.slf4j.Logger LOG=org.slf4j.LoggerFactory.getLogger(ProcessRagGateway.class);
    private final Path python, script;
    private final JsonMapper mapper;
    private final boolean contextSupported;
    /** Empty: the worker inherits the single-site server environment. */
    private final Map<String,Map<String,String>> siteEnvironments;
    /** Null in tests that exercise the transport alone. */
    private final AiProviderGuard guard;
    ProcessRagGateway(String python, String script, JsonMapper mapper) {
        this(python,script,mapper,false);
    }
    ProcessRagGateway(String python,String script,JsonMapper mapper,boolean contextSupported) {
        this(python,script,mapper,contextSupported,Map.of(),null);
    }
    ProcessRagGateway(String python,String script,JsonMapper mapper,boolean contextSupported,
                      Map<String,Map<String,String>> siteEnvironments,AiProviderGuard guard) {
        this.guard=guard;
        this.python = Path.of(python); this.script = Path.of(script); this.mapper = mapper;
        this.contextSupported=contextSupported; this.siteEnvironments=Map.copyOf(siteEnvironments);
        if (!this.python.isAbsolute() || !Files.isExecutable(this.python)
                || !this.script.isAbsolute() || !Files.isRegularFile(this.script))
            throw new IllegalStateException("RAG executable/script paths must be existing absolute paths");
    }
    @Override public boolean ready() { return true; }
    @Override public boolean supportsContext() { return contextSupported; }
    @Override public Execution execute(Input in) throws Exception {
        long remaining = Duration.between(Instant.now(), in.deadline()).toMillis();
        if (remaining <= 0) throw new AiException(504,"AI_TIMEOUT");
        Map<String,String> site = siteEnvironments.get(in.siteId());
        if (!siteEnvironments.isEmpty() && site == null) throw new AiException(503,"AI_CONTENT_NOT_READY");
        ProcessBuilder builder = new ProcessBuilder(python.toString(),script.toString());
        if (site != null) builder.environment().putAll(site);
        if (guard != null) builder.environment().put("RAG_GENERATION_ORDER",guard.generationOrder());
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
            int version = "ko".equals(in.language()) ? 1 : 2;
            Map<String,Object> request = new java.util.LinkedHashMap<>(Map.of("protocolVersion",version,"requestId",in.requestId(),
                    "siteId",in.siteId(),"storyId",in.storyId(),"question",in.question(),
                    "recentTurns",in.recentTurns(),"deadlineAt",AiTypes.time(in.deadline())));
            if (version == 2) request.put("language",in.language());
            byte[] input = mapper.writeValueAsBytes(request);
            process.getOutputStream().write(input); process.getOutputStream().close();
            if (!process.waitFor(remaining,TimeUnit.MILLISECONDS)) throw new AiException(504,"AI_TIMEOUT");
            if (process.exitValue() != 0) throw new AiException(502,"AI_PROVIDER_FAILED");
            JsonNode envelope;
            try {
                envelope = mapper.readerFor(JsonNode.class)
                        .with(tools.jackson.databind.DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                        .readValue(output.get(500,TimeUnit.MILLISECONDS));
                AiJson.fields(envelope,Set.of("protocolVersion","result","error","usage"));
                if (envelope.path("protocolVersion").asInt(-1) != version) throw new IllegalArgumentException();
                JsonNode usage = envelope.path("usage");
                logTimings(usage);
                if (guard != null) guard.record(usage.path("providerCalls"));
                String error=null;
                if(envelope.hasNonNull("error")) {
                    error=envelope.path("error").asString();
                    if(!Set.of("AI_TIMEOUT","AI_PROVIDER_FAILED","AI_PROVIDER_UNAVAILABLE","AI_PROVIDER_RATE_LIMITED","AI_SOURCE_VALIDATION_FAILED","AI_CONTEXT_UNAVAILABLE").contains(error)
                            || envelope.hasNonNull("result")) throw new IllegalArgumentException();
                }
                return new Execution(envelope.path("result"), count(usage,"generationCalls"),
                        count(usage,"embeddingCalls"), tokens(usage),error);
            } catch (RuntimeException e) { throw new AiException(502,"AI_SOURCE_VALIDATION_FAILED"); }
        } finally {
            kill(process); output.cancel(true); reader.shutdownNow();
        }
    }
    /** Operational fields only: no request ID, UID, question, prompt, source, answer or token. */
    private static void logTimings(JsonNode usage) {
        JsonNode calls=usage.path("providerCalls");
        if(calls.isMissingNode() || calls.isNull())return;
        // Two attempts per generation stage + one embedding, plus two attempts for each language-edge stage.
        if(!calls.isArray() || calls.size()>9)throw new IllegalArgumentException();
        for(JsonNode call:calls) {
            AiJson.fields(call,Set.of("stage","provider","elapsedMs","httpStatus","outcome","connectionReused","phaseTimings","failurePhase","failureKind"));
            if(!call.path("provider").isMissingNode() && !Set.of("gemini","openai").contains(call.path("provider").asString()))
                throw new IllegalArgumentException();
            if(!Set.of("planning","embedding","answer","question_translation","answer_localization").contains(call.path("stage").asString())
                    || !call.path("elapsedMs").isIntegralNumber() || call.path("elapsedMs").asLong()<0 || call.path("elapsedMs").asLong()>30000
                    || !Set.of("response_received","api_failed","invalid_response","transport_failed","timeout").contains(call.path("outcome").asString())
                    || !call.path("connectionReused").isBoolean())throw new IllegalArgumentException();
            JsonNode timings=call.path("phaseTimings");
            if(!timings.isMissingNode()) {
                AiJson.fields(timings,Set.of("connect","send","headers","body"));
                for(JsonNode timing:timings) {
                    if(!timing.isIntegralNumber() || timing.asLong()<0 || timing.asLong()>30000)
                        throw new IllegalArgumentException();
                }
            }
            JsonNode failurePhase=call.path("failurePhase"),failureKind=call.path("failureKind");
            if(failurePhase.isMissingNode()!=failureKind.isMissingNode())throw new IllegalArgumentException();
            if(!failurePhase.isMissingNode() &&
                    (!Set.of("connect","send","headers","body").contains(failurePhase.asString())
                    || !Set.of("dns","certificate","tls","timeout","reset","refused","disconnected",
                               "http_protocol","io","invalid_response").contains(failureKind.asString())
                    || !Set.of("invalid_response","transport_failed","timeout").contains(call.path("outcome").asString())))
                throw new IllegalArgumentException();
            JsonNode status=call.path("httpStatus");
            if(!status.isNull() && (!status.isInt() || status.asInt()<100 || status.asInt()>599))throw new IllegalArgumentException();
        }
        LOG.info("AI provider timings {}",calls);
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
