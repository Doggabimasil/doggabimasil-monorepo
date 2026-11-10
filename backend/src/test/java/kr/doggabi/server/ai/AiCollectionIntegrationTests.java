package kr.doggabi.server.ai;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import kr.doggabi.server.auth.TokenVerifier;
import kr.doggabi.server.auth.VerifiedToken;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Composed question -> real summary bridge -> real collection transaction. No provider/network call.
 * Synthetic authentication/catalog are restricted to this test configuration and guarded ai-demo profile.
 */
@SpringBootTest(properties={
        "doggabi.ai.demo.enabled=true", "doggabi.ai.demo.token=synthetic-demo-token-not-a-real-secret",
        "doggabi.ai.request-hmac-key=synthetic-test-hmac-key-never-use-in-production",
        "doggabi.ai.rag.mode=fixture", "server.address=127.0.0.1"})
@AutoConfigureMockMvc
@ActiveProfiles("ai-demo")
@Import(AiCollectionIntegrationTests.CanonicalFixture.class)
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class AiCollectionIntegrationTests {
    private static final String TOKEN="synthetic-demo-token-not-a-real-secret";
    private static final String STORY="JEONGNEUNG-01";
    private static final String UID="ai-demo-user";
    private final String context=UUID.randomUUID().toString(),session=UUID.randomUUID().toString();

    @DynamicPropertySource static void database(DynamicPropertyRegistry p) throws Exception {
        Path dir=Files.createDirectories(Path.of("build/test-db").toAbsolutePath());
        Path db=dir.resolve("ai-collection-"+UUID.randomUUID()+".db");
        p.add("doggabi.db.path",()->db.toString());
    }
    @TestConfiguration static class CanonicalFixture {
        @Bean @Primary AiEvidenceCatalog collectionFixtureCatalog(JsonMapper mapper) throws Exception {
            try(var in=AiCollectionIntegrationTests.class.getResourceAsStream("/ai-demo/evidence.json")) {
                String text=new String(in.readAllBytes(),StandardCharsets.UTF_8)
                        .replace("demo-jeongneung-story",STORY);
                return new AiEvidenceCatalog(mapper.readTree(text),true);
            }
        }
    }
    @MockitoBean TokenVerifier tokens;
    @Autowired MockMvc mvc;
    @Autowired JsonMapper mapper;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach void registeredMemberAndStory() {
        given(tokens.verify(TOKEN)).willReturn(new VerifiedToken(UID,"fixture@example.org",true,"email",null));
        jdbc.update("INSERT INTO stories(story_id,site_id,seq,title,script) VALUES(?,'JEONGNEUNG',1,'합성 도감 이야기','합성 본문')",STORY);
    }
    private JsonNode json(MvcResult r) {
        return mapper.readTree(new String(r.getResponse().getContentAsByteArray(),StandardCharsets.UTF_8));
    }
    private JsonNode postJson(String path,Map<String,?> body,int expected) throws Exception {
        return json(mvc.perform(post(path).header("Authorization","Bearer "+TOKEN)
                .contentType("application/json").content(mapper.writeValueAsString(body)))
                .andExpect(status().is(expected)).andReturn());
    }
    private JsonNode deliveredAnswer() throws Exception {
        var body=Map.of("clientRequestId",UUID.randomUUID().toString(),"contextId",context,"chatSessionId",session,
                "siteId","JEONGNEUNG","storyId",STORY,"question","합성 연결 질문","recentTurns",List.of(),
                "presence",Map.of("latitude",37.0,"longitude",127.0,"accuracyMeters",10,"measuredAt",Instant.now().toString()));
        JsonNode submitted=postJson("/api/v1/ai/questions",body,202);
        String path="/api/v1/ai/questions/"+submitted.path("requestId").asString();
        JsonNode result=null;long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
        do {
            result=json(mvc.perform(get(path).header("Authorization","Bearer "+TOKEN)).andExpect(status().isOk()).andReturn());
            if(!"PROCESSING".equals(result.path("state").asString()))break;
            Thread.sleep(5);
        }while(System.nanoTime()<until);
        assertThat(result.path("state").asString()).isEqualTo("DELIVERY_PENDING");
        return postJson(path+"/receipts",Map.of("deliveryId",result.path("deliveryId").asString()),200);
    }
    private JsonNode preview() throws Exception {
        return postJson("/api/v1/ai/summary-previews",Map.of("clientRequestId",UUID.randomUUID().toString(),
                "contextId",context,"chatSessionId",session,"siteId","JEONGNEUNG","storyId",STORY),200);
    }
    private Map<String,Object> save(String preview,boolean listen) {
        Map<String,Object> body=new LinkedHashMap<>();
        body.put("saveRequestId",UUID.randomUUID().toString());body.put("storyId",STORY);
        body.put("mode",preview==null?"STORY_ONLY":"WITH_SUMMARY");
        if(preview!=null)body.put("summaryPreviewId",preview);
        if(listen)body.put("listening",Map.of("durationMs",1058720,"segments",List.of(List.of(0,846976))));
        return body;
    }
    private JsonNode detail() throws Exception {
        return json(mvc.perform(get("/api/v1/collection/"+STORY).header("Authorization","Bearer "+TOKEN))
                .andExpect(status().isOk()).andReturn());
    }
    private void report(JsonNode answer) throws Exception {
        postJson("/api/v1/ai/reports",Map.of("clientReportId",UUID.randomUUID().toString(),
                "answerId",answer.path("result").path("answerId").asString(),"reason","etc"),200);
    }
    @Test void savesCanonicalPreviewThroughRealBridgeAndReplaysConsumedPreviewWithoutChangingSavedSummary() throws Exception {
        JsonNode answer=deliveredAnswer(),preview=preview();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM collection",Integer.class)).isZero();
        Map<String,Object> body=save(preview.path("previewId").asString(),true);
        JsonNode first=postJson("/api/v1/collection/saves",body,201);
        assertThat(first.path("summary").asString()).isEqualTo("SAVED");
        JsonNode replay=postJson("/api/v1/collection/saves",body,201);
        assertThat(replay.path("replayed").asBoolean()).isTrue();
        assertThat(replay.path("acquiredAt").asString()).isEqualTo(first.path("acquiredAt").asString());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM collection_save_requests",Integer.class)).isEqualTo(1);
        JsonNode detail=detail();
        assertThat(detail.path("summary").path("text").asString()).isEqualTo(preview.path("text").asString());
        assertThat(detail.path("summary").path("sources").get(0).path("sourceId").asString()).isEqualTo("fixture-source-1");
        assertThat(detail.path("summary").path("sources").get(0).path("url").asString()).isEqualTo("https://example.org/fixture");
        report(answer);
        assertThat(detail().path("summary").path("text").asString()).isEqualTo(preview.path("text").asString());
    }
    @Test void reportBeforeCommitInvalidatesRealPreviewAndAllowsStoryOnlyFallback() throws Exception {
        JsonNode answer=deliveredAnswer(),preview=preview();report(answer);
        JsonNode denied=postJson("/api/v1/collection/saves",save(preview.path("previewId").asString(),true),410);
        assertThat(denied.path("code").asString()).isEqualTo("COLL_PREVIEW_INVALID");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM collection",Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM collection_save_requests",Integer.class)).isZero();
        postJson("/api/v1/collection/saves",save(null,true),201);
        assertThat(detail().path("summary").isNull()).isTrue();
    }
    @Test void existingCollectionAddsAndReplacesSummaryWithoutRelisteningAndRequiresExplicitConfirmation() throws Exception {
        postJson("/api/v1/collection/saves",save(null,true),201);
        deliveredAnswer();JsonNode firstPreview=preview();
        Map<String,Object> add=save(firstPreview.path("previewId").asString(),false);
        add.put("listening",Map.of("durationMs",0,"segments",List.of()));
        JsonNode first=postJson("/api/v1/collection/saves",add,200);
        assertThat(first.path("summary").asString()).isEqualTo("SAVED");
        JsonNode next=preview();Map<String,Object> replace=save(next.path("previewId").asString(),false);
        replace.put("listening",Map.of("durationMs",0,"segments",List.of()));
        JsonNode denied=postJson("/api/v1/collection/saves",replace,409);
        assertThat(denied.path("code").asString()).isEqualTo("COLL_REPLACE_CONFIRM_REQUIRED");
        mvc.perform(get("/api/v1/ai/summary-previews/"+next.path("previewId").asString())
                .header("Authorization","Bearer "+TOKEN)).andExpect(status().isOk());
        replace.put("replaceConfirmed",true);
        JsonNode replaced=postJson("/api/v1/collection/saves",replace,200);
        assertThat(replaced.path("summary").asString()).isEqualTo("REPLACED");
        assertThat(replaced.path("acquiredAt").asString()).isEqualTo(first.path("acquiredAt").asString());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM chat_summaries",Integer.class)).isEqualTo(1);
    }
}
