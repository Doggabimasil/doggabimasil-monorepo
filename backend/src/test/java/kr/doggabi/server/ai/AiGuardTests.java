package kr.doggabi.server.ai;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.*;

class AiGuardTests {
    @org.junit.jupiter.api.io.TempDir java.nio.file.Path temporary;

    @Test void demoCanUseExplicitRealLocationPolicyWithoutChangingAuthentication() throws Exception {
        var env=new MockEnvironment().withProperty("doggabi.ai.demo.enabled","true")
                .withProperty("doggabi.ai.demo.token","synthetic-location-test-token")
                .withProperty("server.address","127.0.0.1");
        env.setActiveProfiles("ai-demo");
        var file=temporary.resolve("real-presence.json");
        java.nio.file.Files.writeString(file,"""
                {"approved":true,"sites":{"JEONGNEUNG":[
                {"latitude":37.603,"longitude":127.0037,"radiusMeters":1200}]}}
                """);
        env.setProperty("doggabi.ai.presence.config",file.toString());
        var policy=new AiConfiguration().aiPresencePolicy(env,JsonMapper.builder().build());
        var now=java.time.Instant.now();
        policy.verify("JEONGNEUNG",new AiTypes.Presence(37.60218,127.00566,10,now),now);
        assertThatThrownBy(()->policy.verify("JEONGNEUNG",new AiTypes.Presence(37,127,10,now),now))
                .isInstanceOfSatisfying(AiException.class,e->assertThat(e.code).isEqualTo("AI_NOT_ON_SITE"));
        java.nio.file.Files.writeString(file,"{\"approved\":false}");
        var unapproved=new AiConfiguration().aiPresencePolicy(env,JsonMapper.builder().build());
        assertThatThrownBy(()->unapproved.verify("JEONGNEUNG",new AiTypes.Presence(37.60218,127.00566,10,now),now))
                .isInstanceOfSatisfying(AiException.class,e->assertThat(e.code).isEqualTo("AI_PRESENCE_NOT_CONFIGURED"));
    }
    @Test void productionAuthenticationIsFailClosedUntilTeamVerifierIsInstalled() {
        var verifier=new AiConfiguration().aiMemberVerifier(new MockEnvironment(), new org.springframework.beans.factory.support.DefaultListableBeanFactory().getBeanProvider(kr.doggabi.server.auth.TokenVerifier.class));
        assertThatThrownBy(()->verifier.verify("untrusted-token"))
                .isInstanceOfSatisfying(AiException.class,e->assertThat(e.code).isEqualTo("AUTH_VERIFIER_NOT_CONFIGURED"));
    }
    @Test void fixtureAndDemoModesCannotBeAccidentallyExposed() {
        var config=new AiConfiguration();var mapper=JsonMapper.builder().build();
        MockEnvironment ordinary=new MockEnvironment().withProperty("doggabi.ai.rag.mode","fixture");
        assertThatThrownBy(()->config.aiRagGateway(ordinary,mapper,AiSiteContents.none(),config.aiProviderGuard(ordinary,java.time.Clock.systemUTC()))).isInstanceOf(IllegalStateException.class);
        MockEnvironment publicDemo=new MockEnvironment().withProperty("doggabi.ai.demo.enabled","true")
                .withProperty("doggabi.ai.demo.token","synthetic-long-enough-test-token").withProperty("server.address","0.0.0.0");
        publicDemo.setActiveProfiles("ai-demo");
        assertThatThrownBy(()->config.aiMemberVerifier(publicDemo, new org.springframework.beans.factory.support.DefaultListableBeanFactory().getBeanProvider(kr.doggabi.server.auth.TokenVerifier.class))).isInstanceOf(IllegalStateException.class);
    }
    @Test void unapprovedEvidenceCannotBecomeProductionDataByChangingOnlyGatewayMode() throws Exception {
        JsonMapper mapper=JsonMapper.builder().build();
        try(var in=getClass().getResourceAsStream("/ai-demo/evidence.json")){
            var manifest=mapper.readTree(in);
            assertThat(new AiEvidenceCatalog(manifest,false).available("JEONGNEUNG","demo-jeongneung-story")).isFalse();
            assertThat(new AiEvidenceCatalog(manifest,true).available("JEONGNEUNG","demo-jeongneung-story")).isTrue();
        }
    }
    @Test void realAuthIntegrationCannotUsePublicBindingOrDemoIdentity() throws Exception {
        var config=new AiConfiguration();var mapper=JsonMapper.builder().build();
        MockEnvironment env=new MockEnvironment().withProperty("doggabi.ai.integration.enabled","true")
                .withProperty("server.address","0.0.0.0");
        env.setActiveProfiles("ai-integration");
        assertThatThrownBy(()->config.aiPresencePolicy(env,mapper)).isInstanceOf(IllegalStateException.class);
        env.setProperty("server.address","127.0.0.1");
        env.setProperty("doggabi.ai.integration.enabled","false");
        assertThatThrownBy(()->config.aiPresencePolicy(env,mapper)).isInstanceOf(IllegalStateException.class);
        env.setProperty("doggabi.ai.integration.enabled","true");
        assertThatThrownBy(()->config.aiPresencePolicy(env,mapper)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("explicit presence configuration");
        var file=temporary.resolve("presence.json");
        java.nio.file.Files.writeString(file,"""
                {"approved":true,"sites":{"JEONGNEUNG":[{"latitude":37.0,"longitude":127.0,"radiusMeters":150}],
                 "UIREUNG":[{"latitude":38.0,"longitude":127.0,"radiusMeters":150}],
                 "SIMWOOJANG":[{"latitude":39.0,"longitude":127.0,"radiusMeters":150}]}}
                """);
        env.setProperty("doggabi.ai.presence.config",file.toString());
        var policy=config.aiPresencePolicy(env,mapper);
        var now=java.time.Instant.now();
        policy.verify("JEONGNEUNG",new AiTypes.Presence(37,127,5,now),now);
        policy.verify("UIREUNG",new AiTypes.Presence(38,127,5,now),now);
        policy.verify("SIMWOOJANG",new AiTypes.Presence(39,127,5,now),now);
        assertThatThrownBy(()->policy.verify("UIREUNG",new AiTypes.Presence(37,127,5,now),now))
                .isInstanceOfSatisfying(AiException.class,e->assertThat(e.code).isEqualTo("AI_NOT_ON_SITE"));
        env.setActiveProfiles("ai-integration","ai-demo");
        assertThatThrownBy(()->config.aiMemberVerifier(env,
                new org.springframework.beans.factory.support.DefaultListableBeanFactory()
                        .getBeanProvider(kr.doggabi.server.auth.TokenVerifier.class))).isInstanceOf(IllegalStateException.class);
    }
    @Test void knownAnchorOutsideThisQuestionsRetrievedChunksIsRejected() throws Exception {
        JsonMapper mapper=JsonMapper.builder().build();
        try(var in=getClass().getResourceAsStream("/ai-demo/evidence.json")) {
            var catalog=new AiEvidenceCatalog(mapper.readTree(in),true);
            var answer=new FixtureRagGateway(mapper).execute(new RagGateway.Input("test","JEONGNEUNG",
                    "demo-jeongneung-story","question",java.util.List.of(),java.time.Instant.now().plusSeconds(15))).answer();
            ((tools.jackson.databind.node.ObjectNode)answer).putArray("retrievedChunkIds");
            assertThatThrownBy(()->catalog.validate("JEONGNEUNG","demo-jeongneung-story",answer))
                    .isInstanceOfSatisfying(AiException.class,e->assertThat(e.code).isEqualTo("AI_SOURCE_VALIDATION_FAILED"));
        }
    }
}
