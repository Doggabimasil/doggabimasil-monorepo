package kr.doggabi.server.ai;

import java.nio.file.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.*;

class ProcessRagGatewayTests {
    @TempDir Path dir;
    final JsonMapper mapper=JsonMapper.builder().build();
    private ProcessRagGateway worker(String body) throws Exception {
        Path source=dir.resolve("Worker.java");
        Files.writeString(source,"class Worker { public static void main(String[] args) throws Exception { "+body+" } }");
        return new ProcessRagGateway(Path.of(System.getProperty("java.home"),"bin","java").toString(),source.toString(),mapper);
    }
    private RagGateway.Input input(Instant deadline) {
        return new RagGateway.Input(UUID.randomUUID().toString(),"JEONGNEUNG","test-story","질문",
                List.of(new AiTypes.Turn("answer","이전 질문","검수 답변")),deadline);
    }
    @Test void sendsBoundedSemanticInputOnlyAndSeparatesUsageFromPublicAnswer() throws Exception {
        String json="{\"protocolVersion\":1,\"result\":{\"status\":\"INSUFFICIENT_EVIDENCE\",\"contentVersion\":\"test\",\"sentences\":[{\"kind\":\"limitation\",\"text\":\"확인할 수 없어요.\"}]},\"usage\":{\"generationCalls\":2,\"embeddingCalls\":1,\"totalTokens\":42}}";
        String output=mapper.writeValueAsString(json);
        var gateway=worker("String in=new String(System.in.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);"
                +"if(in.contains(\"latitude\")||in.contains(\"Authorization\")||in.contains(\"uid\"))System.exit(7);"
                +"if(!in.contains(\"recentTurns\"))System.exit(8);System.out.print("+output+");");
        var result=gateway.execute(input(Instant.now().plusSeconds(15)));
        assertThat(result.generationCalls()).isEqualTo(2);
        assertThat(result.embeddingCalls()).isEqualTo(1);
        assertThat(result.totalTokens()).isEqualTo(42);
        assertThat(result.answer().path("status").asString()).isEqualTo("INSUFFICIENT_EVIDENCE");
    }
    @Test void acceptsSanitizedTransportTimingsAndUpstreamCapacityCodeWithoutExposingDiagnostics() throws Exception {
        String json="{\"protocolVersion\":1,\"result\":null,\"error\":\"AI_PROVIDER_UNAVAILABLE\",\"usage\":{\"generationCalls\":1,\"embeddingCalls\":0,\"totalTokens\":null,\"providerCalls\":[{\"stage\":\"planning\",\"elapsedMs\":120,\"httpStatus\":503,\"outcome\":\"api_failed\",\"connectionReused\":false}]}}";
        var gateway=worker("System.out.print("+mapper.writeValueAsString(json)+");");
        var result=gateway.execute(input(Instant.now().plusSeconds(15)));
        assertThat(result.errorCode()).isEqualTo("AI_PROVIDER_UNAVAILABLE");
        assertThat(result.generationCalls()).isEqualTo(1);
        assertThat(result.answer().isNull()).isTrue();
    }
    @Test void rejectsUntrustedDiagnosticTextInsteadOfLoggingIt() throws Exception {
        String json="{\"protocolVersion\":1,\"result\":null,\"error\":\"AI_PROVIDER_FAILED\",\"usage\":{\"providerCalls\":[{\"stage\":\"private-question-text\",\"elapsedMs\":1,\"httpStatus\":503,\"outcome\":\"api_failed\",\"connectionReused\":false}]}}";
        var gateway=worker("System.out.print("+mapper.writeValueAsString(json)+");");
        assertThatThrownBy(()->gateway.execute(input(Instant.now().plusSeconds(15))))
                .isInstanceOfSatisfying(AiException.class,e->assertThat(e.code).isEqualTo("AI_SOURCE_VALIDATION_FAILED"));
    }
    @Test void acceptsNineBoundedAttemptTimingsButRejectsAnUnboundedTrace() throws Exception {
        var call=Map.of("stage","answer","elapsedMs",10,"httpStatus",200,
                "outcome","response_received","connectionReused",false);
        for(int size:List.of(9,10)) {
            String json=mapper.writeValueAsString(Map.of("protocolVersion",1,
                    "error","AI_PROVIDER_FAILED","usage",Map.of("generationCalls",4,
                    "embeddingCalls",1,"providerCalls",Collections.nCopies(size,call))));
            var gateway=worker("System.out.print("+mapper.writeValueAsString(json)+");");
            if(size==9)assertThat(gateway.execute(input(Instant.now().plusSeconds(15))).generationCalls()).isEqualTo(4);
            else assertThatThrownBy(()->gateway.execute(input(Instant.now().plusSeconds(15))))
                    .isInstanceOfSatisfying(AiException.class,e->assertThat(e.code).isEqualTo("AI_SOURCE_VALIDATION_FAILED"));
        }
    }
    @Test void acceptsOnlyFixedPhaseDiagnosticsAndRejectsPrivateOrUnboundedFields() throws Exception {
        for(String variant:List.of("valid","private","negative","orphan")) {
            Map<String,Object> call=new HashMap<>(Map.of("stage","embedding","elapsedMs",120,
                    "outcome","transport_failed","connectionReused",false));
            call.put("httpStatus",null);
            call.put("phaseTimings",Map.of("connect",variant.equals("negative")?-1:120));
            call.put("failurePhase","connect");
            if(!variant.equals("orphan"))call.put("failureKind",variant.equals("private")?"private-secret":"dns");
            String json=mapper.writeValueAsString(Map.of("protocolVersion",1,"error","AI_PROVIDER_FAILED",
                    "usage",Map.of("embeddingCalls",1,"providerCalls",List.of(call))));
            var gateway=worker("System.out.print("+mapper.writeValueAsString(json)+");");
            if(variant.equals("valid"))assertThat(gateway.execute(input(Instant.now().plusSeconds(15))).errorCode())
                    .isEqualTo("AI_PROVIDER_FAILED");
            else assertThatThrownBy(()->gateway.execute(input(Instant.now().plusSeconds(15))))
                    .isInstanceOfSatisfying(AiException.class,e->assertThat(e.code).isEqualTo("AI_SOURCE_VALIDATION_FAILED"));
        }
    }
    @Test void deadlineStopsTheLocalWorkerWithoutRetry() throws Exception {
        var gateway=worker("Thread.sleep(10000);");
        long start=System.nanoTime();
        assertThatThrownBy(()->gateway.execute(input(Instant.now().plusMillis(150))))
                .isInstanceOfSatisfying(AiException.class,e->assertThat(e.code).isEqualTo("AI_TIMEOUT"));
        assertThat(Duration.ofNanos(System.nanoTime()-start)).isLessThan(Duration.ofSeconds(3));
    }
    @Test void rejectsTrailingJsonAndDoesNotExposeWorkerErrors() throws Exception {
        var gateway=worker("System.err.println(\"synthetic-secret-never-return-this\");System.out.print(\"{} {}\");");
        assertThatThrownBy(()->gateway.execute(input(Instant.now().plusSeconds(15))))
                .isInstanceOfSatisfying(AiException.class,e->{
                    assertThat(e.code).isEqualTo("AI_SOURCE_VALIDATION_FAILED");
                    assertThat(e.getMessage()).doesNotContain("synthetic-secret");
                });
    }
    @Test void rejectsOversizedOutputAndMissingAbsolutePaths() throws Exception {
        var gateway=worker("System.out.print(\"x\".repeat(140000));");
        assertThatThrownBy(()->gateway.execute(input(Instant.now().plusSeconds(15)))).isInstanceOf(Exception.class);
        assertThatThrownBy(()->new ProcessRagGateway("relative-python","relative-worker",mapper)).isInstanceOf(IllegalStateException.class);
    }
}
