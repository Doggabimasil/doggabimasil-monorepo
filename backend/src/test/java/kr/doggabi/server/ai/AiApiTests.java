package kr.doggabi.server.ai;

import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.*;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.*;
import org.springframework.test.web.servlet.*;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static kr.doggabi.server.ai.AiTypes.*;

@SpringBootTest(properties={
        "doggabi.ai.demo.enabled=true","doggabi.ai.demo.token=synthetic-demo-token-not-a-real-secret",
        "doggabi.ai.request-hmac-key=synthetic-test-hmac-key-never-use-in-production",
        "server.address=127.0.0.1"})
@AutoConfigureMockMvc
@ActiveProfiles("ai-demo")
@Import(AiApiTests.Fakes.class)
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class AiApiTests {
    @DynamicPropertySource static void database(DynamicPropertyRegistry p) throws Exception {
        Path dir=Files.createDirectories(Path.of("build/test-db").toAbsolutePath());
        Path db=dir.resolve("ai-"+UUID.randomUUID()+".db");
        p.add("doggabi.db.path",()->db.toString());
    }
    static class MutableClock extends Clock {
        volatile Instant now=Instant.parse("2026-11-03T00:00:00Z");
        public ZoneId getZone(){return ZoneOffset.UTC;}
        public Clock withZone(ZoneId ignored){return this;}
        public Instant instant(){return now;}
        void advance(Duration d){now=now.plus(d);}
    }
    static class Gateway implements RagGateway {
        final FixtureRagGateway fixture; final AtomicInteger calls=new AtomicInteger();
        volatile CountDownLatch gate;
        volatile Input last;
        volatile String error;
        Gateway(JsonMapper mapper){fixture=new FixtureRagGateway(mapper);}
        public boolean ready(){return true;}
        public Execution execute(Input input) throws Exception {
            last=input;calls.incrementAndGet();
            CountDownLatch g=gate;if(g!=null)g.await();
            if(error!=null)return new Execution(null,2,1,42L,error);
            var output=fixture.execute(input);
            return new Execution(output.answer(),2,1,42L);
        }
    }
    @TestConfiguration static class Fakes {
        @Bean @Primary MutableClock clock(){return new MutableClock();}
        @Bean @Primary Gateway gateway(JsonMapper m){return new Gateway(m);}
        @Bean @Primary AiMemberVerifier members(){
            return token->switch(token){
                case "test-alice-auth" -> new AiMemberVerifier.VerifiedMember("alice",true);
                case "test-bob-auth" -> new AiMemberVerifier.VerifiedMember("bob",true);
                case "test-unverified-auth" -> new AiMemberVerifier.VerifiedMember("alice",false);
                case "test-missing-member" -> new AiMemberVerifier.VerifiedMember("missing",true);
                default -> throw new AiException(401,"AUTH_REQUIRED");
            };
        }
    }
    @Autowired MockMvc mvc;
    @Autowired JsonMapper mapper;
    @Autowired JdbcTemplate jdbc;
    @Autowired MutableClock clock;
    @Autowired Gateway gateway;
    @Autowired AiQuestionService service;
    @Autowired AiRepository repo;
    @Autowired AiEvidenceCatalog catalog;
    @Autowired AiPresencePolicy presence;
    @Autowired AiSettings settings;
    @Autowired org.springframework.transaction.support.TransactionTemplate tx;
    @Autowired AiStoreLock storeLock;
    final String context=UUID.randomUUID().toString(),session=UUID.randomUUID().toString();
    @BeforeEach void members(){
        for(String uid:List.of("alice","bob"))
            jdbc.update("INSERT INTO users(uid,nickname,provider,terms_version,agreed_at,age_confirmed,status) VALUES(?,?,'email','test','2026-11-03T00:00:00Z',1,'active')",uid,uid);
    }
    private Map<String,Object> question(String text){
        Map<String,Object> n=new LinkedHashMap<>();
        n.put("clientRequestId",UUID.randomUUID().toString());n.put("contextId",context);n.put("chatSessionId",session);
        n.put("siteId","JEONGNEUNG");n.put("storyId","demo-jeongneung-story");n.put("question",text);
        n.put("presence",new LinkedHashMap<>(Map.of("latitude",37.000123,"longitude",127.0,
                "accuracyMeters",10,"measuredAt",clock.instant().toString())));
        n.put("recentTurns",List.of());return n;
    }
    private JsonNode create(Map<String,Object> q) throws Exception {
        return json(mvc.perform(post("/api/v1/ai/questions").header("Authorization","Bearer test-alice-auth")
                .contentType("application/json").content(mapper.writeValueAsString(q))).andExpect(status().isAccepted()).andReturn());
    }
    private JsonNode json(MvcResult r){return mapper.readTree(new String(r.getResponse().getContentAsByteArray(),java.nio.charset.StandardCharsets.UTF_8));}
    private JsonNode getResult(String id) throws Exception {
        return json(mvc.perform(get("/api/v1/ai/questions/"+id).header("Authorization","Bearer test-alice-auth"))
                .andExpect(status().isOk()).andReturn());
    }
    private JsonNode await(String id) throws Exception {
        long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
        JsonNode value;
        do {value=getResult(id);if(!value.path("state").asString().equals("PROCESSING"))return value;Thread.sleep(5);}
        while(System.nanoTime()<end);
        throw new AssertionError("Question did not finish");
    }
    private JsonNode receipt(JsonNode answer) throws Exception {
        return json(mvc.perform(post("/api/v1/ai/questions/"+answer.path("requestId").asString()+"/receipts")
                .header("Authorization","Bearer test-alice-auth").contentType("application/json")
                .content(mapper.writeValueAsString(Map.of("deliveryId",answer.path("deliveryId").asString()))))
                .andExpect(status().isOk()).andReturn());
    }
    private void called(int number) throws Exception {
        long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
        while(gateway.calls.get()<number && System.nanoTime()<end)Thread.sleep(5);
        assertThat(gateway.calls.get()).isEqualTo(number);
    }
    @Test void syntheticAiCredentialCannotAuthorizeMemberOrVoiceEndpoints() throws Exception {
        mvc.perform(get("/api/v1/members/me")
                .header("Authorization", "Bearer synthetic-demo-token-not-a-real-secret"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("AUTH_REQUIRED"));
        mvc.perform(post("/api/v1/voice/speech").contentType("application/json")
                .header("Authorization", "Bearer synthetic-demo-token-not-a-real-secret")
                .content("{\"siteId\":\"JEONGNEUNG\",\"text\":\"검증 문장\"}"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("AUTH_REQUIRED"));
    }

    @Test void deliveryChargesOnceAndStoresNoQuestionLocationOrToken() throws Exception {
        String text="private-question-sentinel-한글";
        var q=question(text);String id=create(q).path("requestId").asString();JsonNode answer=await(id);
        assertThat(answer.path("state").asString()).isEqualTo("DELIVERY_PENDING");
        assertThat(answer.path("questionCharge").asString()).isEqualTo("PENDING");
        assertThat(jdbc.queryForObject("SELECT charged FROM ai_question_daily_usage WHERE uid='alice'",Integer.class)).isZero();
        assertThat(answer.path("result").path("sources").get(0).path("url").asString()).isEqualTo("https://example.org/fixture");
        try(var stream=getClass().getResourceAsStream("/static/openapi/ai-api.json")) {
            JsonNode spec=mapper.readTree(stream);
            Set<String> actual=new HashSet<>(),declared=new HashSet<>();
            for(String key:answer.propertyNames())actual.add(key);
            for(String key:spec.path("components").path("schemas").path("View").path("properties").propertyNames())declared.add(key);
            assertThat(actual).isEqualTo(declared);
            assertThat(answer.path("questionCharge").asString()).isNotEqualTo("RESERVED");
        }
        assertThat(receipt(answer).path("questionCharge").asString()).isEqualTo("CHARGED");
        assertThat(receipt(answer).path("questionCharge").asString()).isEqualTo("CHARGED");
        assertThat(gateway.calls.get()).isEqualTo(1);
        for(String table:List.of("ai_question_requests","ai_question_daily_usage","ai_generation_monthly_usage","ai_generation_attempts")){
            String persisted=mapper.writeValueAsString(jdbc.queryForList("SELECT * FROM "+table));
            assertThat(persisted).doesNotContain(text,"test-alice-auth","37.000123","latitude","longitude");
        }
        assertThat(jdbc.queryForObject("SELECT charged FROM ai_question_daily_usage WHERE uid='alice'",Integer.class)).isEqualTo(1);
    }
    @Test void duplicateIgnoresFreshCoordinatesButRejectsChangedQuestionAndRetryMetadata() throws Exception {
        var q=question("동일 질문");String id=create(q).path("requestId").asString();JsonNode answer=await(id);
        q.remove("presence");
        assertThat(create(q).path("requestId").asString()).isEqualTo(id);
        q.put("question","다른 질문");
        mvc.perform(post("/api/v1/ai/questions").header("Authorization","Bearer test-alice-auth").contentType("application/json")
                .content(mapper.writeValueAsString(q))).andExpect(status().isConflict()).andExpect(jsonPath("$.error.code").value("AI_REQUEST_ID_REUSED"));
        q.put("question","동일 질문");q.put("retryOfRequestId",UUID.randomUUID().toString());
        mvc.perform(post("/api/v1/ai/questions").header("Authorization","Bearer test-alice-auth").contentType("application/json")
                .content(mapper.writeValueAsString(q))).andExpect(status().isConflict());
        receipt(answer);assertThat(gateway.calls.get()).isEqualTo(1);
    }
    @Test void authenticationMembershipAndOwnershipFailBeforeGeneration() throws Exception {
        String body=mapper.writeValueAsString(question("질문"));
        mvc.perform(post("/api/v1/ai/questions").contentType("application/json").content(body)).andExpect(status().isUnauthorized());
        jdbc.update("UPDATE users SET status='deletion_pending' WHERE uid='alice'");
        mvc.perform(post("/api/v1/ai/questions").header("Authorization","Bearer test-alice-auth").contentType("application/json").content(body))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.error.code").value("AUTH_ACCOUNT_DELETING"));
        assertThat(gateway.calls.get()).isZero();
        jdbc.update("UPDATE users SET status='active' WHERE uid='alice'");
        String id=create(question("질문")).path("requestId").asString();await(id);
        mvc.perform(get("/api/v1/ai/questions/"+id).header("Authorization","Bearer test-bob-auth")).andExpect(status().isNotFound());
    }
    @Test void locationFreshnessAccuracyRangeAndForgedFlagsAreRejected() throws Exception {
        for(Map<String,Object> point:List.of(
                Map.<String,Object>of("latitude",38.0,"longitude",127.0,"accuracyMeters",10,"measuredAt",clock.instant().toString()),
                Map.<String,Object>of("latitude",37.0,"longitude",127.0,"accuracyMeters",51,"measuredAt",clock.instant().toString()),
                Map.<String,Object>of("latitude",37.0,"longitude",127.0,"accuracyMeters",10,"measuredAt",clock.instant().minusSeconds(31).toString()),
                Map.<String,Object>of("latitude",37.0,"longitude",127.0,"accuracyMeters",10,"measuredAt",clock.instant().plusSeconds(6).toString()))) {
            var q=question("질문");q.put("presence",point);
            mvc.perform(post("/api/v1/ai/questions").header("Authorization","Bearer test-alice-auth").contentType("application/json")
                    .content(mapper.writeValueAsString(q))).andExpect(status().isForbidden());
        }
        var forged=question("질문");forged.put("onSite",true);
        mvc.perform(post("/api/v1/ai/questions").header("Authorization","Bearer test-alice-auth").contentType("application/json")
                .content(mapper.writeValueAsString(forged))).andExpect(status().isBadRequest());
        assertThat(gateway.calls.get()).isZero();
    }
    @Test void unicodeLimitAndBoundedBodyRejectBeforeGenerating() throws Exception {
        var q=question("😀".repeat(501));
        mvc.perform(post("/api/v1/ai/questions").header("Authorization","Bearer test-alice-auth").contentType("application/json")
                .content(mapper.writeValueAsString(q))).andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/ai/questions").header("Authorization","Bearer test-alice-auth").contentType("application/json")
                .content("x".repeat(16385))).andExpect(status().isPayloadTooLarge());
        assertThat(gateway.calls.get()).isZero();
        await(create(question("😀".repeat(500))).path("requestId").asString());
    }
    @Test void cancelAndTimeoutDiscardLateResultButKeepGenerationLockUntilWorkerEnds() throws Exception {
        gateway.gate=new CountDownLatch(1);
        String id=create(question("질문")).path("requestId").asString();called(1);
        mvc.perform(post("/api/v1/ai/questions/"+id+"/cancel").header("Authorization","Bearer test-alice-auth"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("CANCELLED"));
        mvc.perform(post("/api/v1/ai/questions").header("Authorization","Bearer test-alice-auth").contentType("application/json")
                .content(mapper.writeValueAsString(question("새 질문")))).andExpect(status().isConflict());
        clock.advance(Duration.ofSeconds(16));gateway.gate.countDown();Thread.sleep(30);
        JsonNode cancelled=getResult(id);assertThat(cancelled.path("state").asString()).isEqualTo("CANCELLED");
        assertThat(cancelled.path("result").isNull()).isTrue();
        assertThat(cancelled.path("questionCharge").asString()).isEqualTo("NOT_CHARGED");
    }
    @Test void timeoutWithoutReceiptNeverChargesOrRestoresLateAnswer() throws Exception {
        gateway.gate=new CountDownLatch(1);
        String id=create(question("질문")).path("requestId").asString();called(1);
        clock.advance(Duration.ofSeconds(15));
        assertThat(getResult(id).path("state").asString()).isEqualTo("TIMED_OUT");
        gateway.gate.countDown();Thread.sleep(30);
        assertThat(getResult(id).path("result").isNull()).isTrue();
        assertThat(jdbc.queryForObject("SELECT charged+reserved FROM ai_question_daily_usage WHERE uid='alice'",Integer.class)).isZero();
    }
    @Test void allResultStatesHaveCorrectReceiptChargeAndVoiceRules() throws Exception {
        for(String mode:List.of("abstain","refused","clarify","partial")){
            clock.advance(Duration.ofSeconds(61));
            var answer=await(create(question("fixture:"+mode)).path("requestId").asString());
            assertThat(answer.path("result").path("voiceEligible").asBoolean()).isEqualTo(mode.equals("partial"));
            String charge=receipt(answer).path("questionCharge").asString();
            assertThat(charge).isEqualTo(mode.equals("abstain")||mode.equals("partial")?"CHARGED":"NOT_CHARGED");
        }
    }
    @Test void invalidSourceFailsWithoutChargeAndRetainsActualUsageMetadata() throws Exception {
        var failed=await(create(question("fixture:bad-source")).path("requestId").asString());
        assertThat(failed.path("state").asString()).isEqualTo("FAILED");
        assertThat(failed.path("error").path("code").asString()).isEqualTo("AI_SOURCE_VALIDATION_FAILED");
        assertThat(failed.path("result").isNull()).isTrue();
        assertThat(failed.path("questionCharge").asString()).isEqualTo("NOT_CHARGED");
        assertThat(jdbc.queryForObject("SELECT generation_calls FROM ai_generation_attempts",Integer.class)).isEqualTo(2);
    }
    @Test void upstreamCapacityAndQuotaFailuresReleaseUserQuotaWithoutAutomaticRetry() throws Exception {
        for(String code:List.of("AI_PROVIDER_UNAVAILABLE","AI_PROVIDER_RATE_LIMITED")) {
            gateway.error=code;
            var failed=await(create(question("질문")).path("requestId").asString());
            assertThat(failed.path("state").asString()).isEqualTo("FAILED");
            assertThat(failed.path("error").path("code").asString()).isEqualTo(code);
            assertThat(failed.path("error").path("retryable").asBoolean()).isTrue();
            assertThat(failed.path("questionCharge").asString()).isEqualTo("NOT_CHARGED");
            assertThat(failed.path("result").isNull()).isTrue();
            assertThat(jdbc.queryForObject("SELECT charged+reserved FROM ai_question_daily_usage WHERE uid='alice'",Integer.class)).isZero();
        }
        assertThat(gateway.calls.get()).isEqualTo(2);
    }
    @Test void retryIsManualSameSemanticInputAndOnlyOneAttempt() throws Exception {
        var original=question("fixture:timeout");JsonNode failed=await(create(original).path("requestId").asString());
        var retry=new LinkedHashMap<>(original);retry.put("clientRequestId",UUID.randomUUID().toString());retry.put("retryOfRequestId",failed.path("requestId").asString());
        JsonNode second=await(create(retry).path("requestId").asString());
        assertThat(second.path("state").asString()).isEqualTo("TIMED_OUT");
        retry.put("clientRequestId",UUID.randomUUID().toString());
        mvc.perform(post("/api/v1/ai/questions").header("Authorization","Bearer test-alice-auth").contentType("application/json")
                .content(mapper.writeValueAsString(retry))).andExpect(status().isConflict()).andExpect(jsonPath("$.error.code").value("AI_RETRY_EXHAUSTED"));
        assertThat(gateway.calls.get()).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT attempts FROM ai_generation_monthly_usage",Integer.class)).isEqualTo(2);
    }
    @Test void minuteDailyAndMonthlyLimitsDoNotCallGatewayWhenBlocked() throws Exception {
        for(int i=0;i<3;i++)receipt(await(create(question("질문"+i)).path("requestId").asString()));
        var q=question("한도 질문");
        mvc.perform(post("/api/v1/ai/questions").header("Authorization","Bearer test-alice-auth").contentType("application/json")
                .content(mapper.writeValueAsString(q))).andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.error.code").value("AI_RATE_LIMIT"));
        clock.advance(Duration.ofSeconds(61));
        jdbc.update("UPDATE ai_question_daily_usage SET charged=20 WHERE uid='alice'");
        q=question("일 한도");
        mvc.perform(post("/api/v1/ai/questions").header("Authorization","Bearer test-alice-auth").contentType("application/json")
                .content(mapper.writeValueAsString(q))).andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.error.code").value("AI_DAILY_LIMIT"));
        jdbc.update("UPDATE ai_question_daily_usage SET charged=0 WHERE uid='alice'");
        jdbc.update("UPDATE ai_generation_monthly_usage SET attempts=1000");
        q=question("월 한도");
        mvc.perform(post("/api/v1/ai/questions").header("Authorization","Bearer test-alice-auth").contentType("application/json")
                .content(mapper.writeValueAsString(q))).andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.error.code").value("AI_MONTHLY_LIMIT"));
        assertThat(gateway.calls.get()).isEqualTo(3);
    }
    @Test void recentTurnsUseOnlyOwnedCompletedServerTextAndReportedAnswersAreExcluded() throws Exception {
        JsonNode first=receipt(await(create(question("첫 질문")).path("requestId").asString()));
        String aid=first.path("result").path("answerId").asString();
        var q=question("그 사람은 왜?");q.put("recentTurns",List.of(Map.of("answerId",aid)));
        receipt(await(create(q).path("requestId").asString()));
        assertThat(gateway.last.recentTurns()).hasSize(1);
        assertThat(gateway.last.recentTurns().get(0).question()).isEqualTo("첫 질문");
        service.excludeReportedAnswer("alice",aid);
        q.put("clientRequestId",UUID.randomUUID().toString());
        mvc.perform(post("/api/v1/ai/questions").header("Authorization","Bearer test-alice-auth").contentType("application/json")
                .content(mapper.writeValueAsString(q))).andExpect(status().isBadRequest()).andExpect(jsonPath("$.error.code").value("AI_CONTEXT_UNAVAILABLE"));
        assertThat(gateway.calls.get()).isEqualTo(2);
    }
    @Test void completedReceiptSurvivesMemoryExpiryAndRequestMetadataExpiresAfter24Hours() throws Exception {
        JsonNode answer=receipt(await(create(question("첫 질문")).path("requestId").asString()));
        clock.advance(Duration.ofMinutes(31));
        JsonNode expired=getResult(answer.path("requestId").asString());
        assertThat(expired.path("state").asString()).isEqualTo("COMPLETED");
        assertThat(expired.path("result").isNull()).isTrue();
        assertThat(expired.path("questionCharge").asString()).isEqualTo("CHARGED");
        assertThat(receipt(answer).path("questionCharge").asString()).isEqualTo("CHARGED");
        clock.advance(Duration.ofHours(24));service.sweep();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ai_question_requests",Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ai_generation_attempts",Integer.class)).isZero();
    }
    @Test void closingSessionPurgesOriginalTextAndIsIdempotent() throws Exception {
        JsonNode first=receipt(await(create(question("세션 질문")).path("requestId").asString()));
        for(int i=0;i<2;i++)mvc.perform(post("/api/v1/ai/sessions/"+session+"/close").header("Authorization","Bearer test-alice-auth"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("CLOSED"));
        JsonNode closed=getResult(first.path("requestId").asString());
        assertThat(closed.path("result").isNull()).isTrue();
        assertThat(closed.path("questionCharge").asString()).isEqualTo("CHARGED");
    }
    @Test void restartMakesUndeliveredResultUnavailableWithoutChargingOrRegenerating() throws Exception {
        String id=create(question("재시작 질문")).path("requestId").asString();await(id);
        int attempts=gateway.calls.get();
        // Simulate a new API service with the same durable metadata and no in-memory body.
        AiQuestionService restarted=new AiQuestionService(repo,gateway,catalog,presence,settings,clock,mapper,tx,storeLock);
        try {
            var view=restarted.get("alice",id);
            assertThat(view.state()).isEqualTo(State.RESULT_UNAVAILABLE);
            assertThat(view.result()).isNull();
            assertThat(view.questionCharge()).isEqualTo(Charge.NOT_CHARGED);
            assertThat(gateway.calls.get()).isEqualTo(attempts);
            assertThat(jdbc.queryForObject("SELECT charged+reserved FROM ai_question_daily_usage WHERE uid='alice'",Integer.class)).isZero();
        } finally {restarted.close();}
    }
    @Test void twoConcurrentPostsWithSameClientIdCreateOneGeneration() throws Exception {
        gateway.gate=new CountDownLatch(1);var q=question("중복 질문");
        String id=create(q).path("requestId").asString();called(1);
        assertThat(create(q).path("requestId").asString()).isEqualTo(id);
        assertThat(gateway.calls.get()).isEqualTo(1);
        gateway.gate.countDown();await(id);
    }
    @Test void reportCommittedDuringGenerationInvalidatesTheOldContextResult() throws Exception {
        JsonNode first=receipt(await(create(question("첫 질문")).path("requestId").asString()));
        String aid=first.path("result").path("answerId").asString();
        gateway.gate=new CountDownLatch(1);
        var q=question("이전 설명에 이어서");q.put("recentTurns",List.of(Map.of("answerId",aid)));
        String id=create(q).path("requestId").asString();called(2);
        service.excludeReportedAnswer("alice",aid);gateway.gate.countDown();
        JsonNode result=await(id);
        assertThat(result.path("state").asString()).isEqualTo("FAILED");
        assertThat(result.path("error").path("code").asString()).isEqualTo("AI_CONTEXT_UNAVAILABLE");
        assertThat(result.path("result").isNull()).isTrue();
    }
    @Test void memberDeletionCascadesPersonalRequestAndDailyMetadata() throws Exception {
        receipt(await(create(question("계정 삭제 질문")).path("requestId").asString()));
        jdbc.update("DELETE FROM users WHERE uid='alice'");
        service.sweep();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ai_question_requests WHERE uid='alice'",Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ai_question_daily_usage WHERE uid='alice'",Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ai_generation_attempts",Integer.class)).isZero();
    }

    @Test void verifiedGuestHasOwnQuotaWithoutCreatingAFakeMemberAndLinksOnRegistration() throws Exception {
        var q=question("질문");
        JsonNode created=json(mvc.perform(post("/api/v1/ai/questions")
                .header("Authorization","Bearer test-missing-member").contentType("application/json")
                .content(mapper.writeValueAsString(q))).andExpect(status().isAccepted()).andReturn());
        String id=created.path("requestId").asString();
        JsonNode answer=created;
        for(int i=0;i<100 && answer.path("state").asString().equals("PROCESSING");i++) {
            Thread.sleep(10);
            answer=json(mvc.perform(get("/api/v1/ai/questions/"+id).header("Authorization","Bearer test-missing-member"))
                    .andExpect(status().isOk()).andReturn());
        }
        assertThat(answer.path("state").asString()).isEqualTo("DELIVERY_PENDING");
        String receipt=mapper.writeValueAsString(Map.of("deliveryId",answer.path("deliveryId").asString()));
        for(int i=0;i<2;i++) mvc.perform(post("/api/v1/ai/questions/"+id+"/receipts")
                .header("Authorization","Bearer test-missing-member").contentType("application/json").content(receipt))
                .andExpect(status().isOk()).andExpect(jsonPath("$.questionCharge").value("CHARGED"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE uid='missing'",Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT charged FROM ai_question_daily_usage WHERE uid='missing'",Integer.class)).isEqualTo(1);
        mvc.perform(get("/api/v1/ai/questions/"+id).header("Authorization","Bearer test-bob-auth")).andExpect(status().isNotFound());
        jdbc.update("INSERT INTO users(uid,nickname,provider,terms_version,agreed_at,age_confirmed,status) VALUES('missing','guest-upgraded','email','test','2026-11-03T00:00:00Z',1,'active')");
        assertThat(jdbc.queryForObject("SELECT member_uid FROM ai_principals WHERE uid='missing'",String.class)).isEqualTo("missing");
        assertThat(jdbc.queryForObject("SELECT charged FROM ai_question_daily_usage WHERE uid='missing'",Integer.class)).isEqualTo(1);
        jdbc.update("DELETE FROM users WHERE uid='missing'");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ai_principals WHERE uid='missing'",Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ai_question_requests WHERE uid='missing'",Integer.class)).isZero();
        assertThat(jdbc.queryForList("PRAGMA foreign_key_check")).isEmpty();
    }
    @Test void unverifiedEmailCanAskButDoesNotBypassMembershipEndpoints() throws Exception {
        mvc.perform(post("/api/v1/ai/questions").header("Authorization","Bearer test-unverified-auth")
                .contentType("application/json").content(mapper.writeValueAsString(question("질문"))))
                .andExpect(status().isAccepted());
        assertThat(repo.active("alice")).isTrue();
    }

    @Test void unusedGuestIdentityIsPurgedWithoutDeletingRegisteredMembers() {
        repo.member("orphan-guest");
        repo.purge("2026-11-04T00:00:00Z","2026-11-04","2026-11");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ai_principals WHERE uid='orphan-guest'",Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ai_principals WHERE uid='alice'",Integer.class)).isEqualTo(1);
    }
}
