package kr.doggabi.server.ai;

import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.*;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** 위치기반서비스 이용약관에 동의하지 않은 회원의 AI 질문은 위치 판정·생성 전에 거절한다(위치정보법 제18조). */
@SpringBootTest(properties={
        "doggabi.ai.demo.enabled=true","doggabi.ai.demo.token=synthetic-demo-token-not-a-real-secret",
        "doggabi.ai.request-hmac-key=synthetic-test-hmac-key-never-use-in-production",
        "server.address=127.0.0.1","doggabi.ai.location-consent-required=true"})
@AutoConfigureMockMvc
@ActiveProfiles("ai-demo")
@Import(AiApiTests.Fakes.class)
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class AiLocationConsentTests {
    @DynamicPropertySource static void database(DynamicPropertyRegistry p) throws Exception {
        Path dir=Files.createDirectories(Path.of("build/test-db").toAbsolutePath());
        Path db=dir.resolve("ai-consent-"+UUID.randomUUID()+".db");
        p.add("doggabi.db.path",()->db.toString());
    }
    @Autowired MockMvc mvc;
    @Autowired JsonMapper mapper;
    @Autowired JdbcTemplate jdbc;
    @Autowired AiApiTests.MutableClock clock;
    @Autowired AiApiTests.Gateway gateway;

    @BeforeEach void member(){
        jdbc.update("INSERT INTO users(uid,nickname,provider,terms_version,agreed_at,age_confirmed,status,consent_location) "
                +"VALUES('alice','alice','email','test','2026-11-03T00:00:00Z',1,'active',0)");
    }
    private String question(){return question(null);}
    private String question(Boolean consent){
        Map<String,Object> n=new LinkedHashMap<>();
        n.put("clientRequestId",UUID.randomUUID().toString());n.put("contextId",UUID.randomUUID().toString());
        n.put("chatSessionId",UUID.randomUUID().toString());
        n.put("siteId","JEONGNEUNG");n.put("storyId","demo-jeongneung-story");n.put("question","왜 이곳에 묻혔어?");
        n.put("presence",new LinkedHashMap<>(Map.of("latitude",37.000123,"longitude",127.0,
                "accuracyMeters",10,"measuredAt",clock.instant().toString())));
        n.put("recentTurns",List.of());
        if(consent!=null)n.put("locationConsent",consent);
        return mapper.writeValueAsString(n);
    }

    @Test void questionWithoutLocationConsentIsRejectedBeforePresenceOrGeneration() throws Exception {
        String body=question();
        mvc.perform(post("/api/v1/ai/questions").header("Authorization","Bearer test-alice-auth")
                        .contentType("application/json").content(body))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("AI_LOCATION_CONSENT_REQUIRED"))
                .andExpect(jsonPath("$.error.retryable").value(false));
        assertThat(gateway.calls.get()).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ai_question_requests",Integer.class)).isZero();

        jdbc.update("UPDATE users SET consent_location=1 WHERE uid='alice'");
        mvc.perform(post("/api/v1/ai/questions").header("Authorization","Bearer test-alice-auth")
                        .contentType("application/json").content(body))
                .andExpect(status().isAccepted());
    }

    @Test void consentGivenInTheAppIsAcceptedAndStoredForMembers() throws Exception {
        mvc.perform(post("/api/v1/ai/questions").header("Authorization","Bearer test-alice-auth")
                        .contentType("application/json").content(question(true)))
                .andExpect(status().isAccepted());
        assertThat(jdbc.queryForObject("SELECT consent_location FROM users WHERE uid='alice'",Integer.class)).isEqualTo(1);
    }

    @Test void guestsNeedTheInAppConsentFlag() throws Exception {
        mvc.perform(post("/api/v1/ai/questions").header("Authorization","Bearer test-missing-member")
                        .contentType("application/json").content(question()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("AI_LOCATION_CONSENT_REQUIRED"));
        mvc.perform(post("/api/v1/ai/questions").header("Authorization","Bearer test-missing-member")
                        .contentType("application/json").content(question(false)))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/ai/questions").header("Authorization","Bearer test-missing-member")
                        .contentType("application/json").content(question(true)))
                .andExpect(status().isAccepted());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE uid='missing'",Integer.class)).isZero();
    }

    @Test void nonBooleanConsentIsAnInvalidQuestion() throws Exception {
        String body=question().replace("\"recentTurns\":[]","\"recentTurns\":[],\"locationConsent\":\"yes\"");
        mvc.perform(post("/api/v1/ai/questions").header("Authorization","Bearer test-alice-auth")
                        .contentType("application/json").content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("AI_INVALID_QUESTION"));
    }
}
