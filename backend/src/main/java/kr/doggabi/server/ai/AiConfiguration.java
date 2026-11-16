package kr.doggabi.server.ai;

import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.util.Arrays;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.*;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Configuration
@EnableScheduling
class AiConfiguration {
    @Bean @ConditionalOnMissingBean Clock aiClock() {return Clock.systemUTC();}
    @Bean AiSettings aiSettings(Environment env) {return AiSettings.from(env);}
    @Bean @ConditionalOnMissingBean TransactionTemplate aiTransaction(PlatformTransactionManager manager) {
        return new TransactionTemplate(manager);
    }
    private boolean demo(Environment env) {return Arrays.asList(env.getActiveProfiles()).contains("ai-demo");}
    /** Real Firebase + experimental content: opt-in loopback test only, never a public deployment. */
    private boolean integration(Environment env) {
        boolean enabled = Arrays.asList(env.getActiveProfiles()).contains("ai-integration");
        if (enabled && (demo(env)
                || !env.getProperty("doggabi.ai.integration.enabled",Boolean.class,false)
                || !java.util.Set.of("127.0.0.1","::1").contains(env.getProperty("server.address",""))))
            throw new IllegalStateException("AI integration requires explicit enable, loopback binding and real Firebase authentication");
        return enabled;
    }
    private void guardDemo(Environment env) {
        if(!env.getProperty("doggabi.ai.demo.enabled",Boolean.class,false)
                || !java.util.Set.of("127.0.0.1","::1").contains(env.getProperty("server.address",""))
                || env.getProperty("doggabi.ai.demo.token","").length()<24)
            throw new IllegalStateException("AI demo requires explicit enable, loopback binding and a 24+ character token");
    }
    /** Synthetic AI credentials never authorize the member or speech endpoints. */
    @Bean @Profile("ai-demo")
    kr.doggabi.server.auth.TokenVerifier demoRejectingFirebaseVerifier(Environment env) {
        guardDemo(env);
        return token -> { throw new kr.doggabi.server.auth.TokenVerifier.InvalidTokenException("Real Firebase authentication is disabled in ai-demo", null); };
    }
    @Bean @ConditionalOnMissingBean(AiMemberVerifier.class)
    AiMemberVerifier aiMemberVerifier(Environment env, org.springframework.beans.factory.ObjectProvider<kr.doggabi.server.auth.TokenVerifier> shared) {
        integration(env);
        if(!demo(env)) {
            var verifier = shared.getIfAvailable();
            if (verifier == null) return token->{throw new AiException(503,"AUTH_VERIFIER_NOT_CONFIGURED");};
            return new FirebaseAiMemberVerifier(verifier);
        }
        guardDemo(env);
        byte[] expected=env.getRequiredProperty("doggabi.ai.demo.token").getBytes(StandardCharsets.UTF_8);
        return token->{
            if(!MessageDigest.isEqual(expected,token.getBytes(StandardCharsets.UTF_8))) throw new AiException(401,"AUTH_REQUIRED");
            return new AiMemberVerifier.VerifiedMember("ai-demo-user",true);
        };
    }
    /** Optional multi-site content map; unset keeps the single-site manifest and worker environment. */
    @Bean AiSiteContents aiSiteContents(Environment env,JsonMapper mapper) throws java.io.IOException {
        String name=env.getProperty("doggabi.ai.rag.sites","");
        if(name.isBlank()) return AiSiteContents.none();
        if(!env.getProperty("doggabi.ai.rag.manifest","").isBlank())
            throw new IllegalStateException("Configure either doggabi.ai.rag.sites or doggabi.ai.rag.manifest");
        Path path=Path.of(name);
        if(!path.isAbsolute() || !Files.isRegularFile(path)) throw new IllegalStateException("AI configuration file requires an existing absolute path");
        return AiSiteContents.load(path,mapper);
    }
    @Bean AiEvidenceCatalog aiEvidenceCatalog(Environment env,JsonMapper mapper,AiSiteContents sites) throws java.io.IOException {
        JsonNode manifest;
        if(demo(env) && env.getProperty("doggabi.ai.rag.mode","disabled").equals("fixture")) {
            guardDemo(env);
            try(var in=getClass().getResourceAsStream("/ai-demo/evidence.json")) {manifest=mapper.readTree(in);}
        } else if(sites.configured()) {
            return new AiEvidenceCatalog(sites.manifests(),demo(env) || integration(env));
        } else manifest=readOptional(env,"doggabi.ai.rag.manifest",mapper);
        return new AiEvidenceCatalog(manifest,demo(env) || integration(env));
    }
    @Bean AiPresencePolicy aiPresencePolicy(Environment env,JsonMapper mapper) throws java.io.IOException {
        boolean internalIntegration=integration(env);
        if(demo(env)) {
            guardDemo(env);
            JsonNode configured = readOptional(env,"doggabi.ai.presence.config",mapper);
            if (configured != null) return new AiPresencePolicy(configured);
            return new AiPresencePolicy(mapper.readTree("""
                {"approved":true,"maxAgeSeconds":30,"maxAccuracyMeters":50,"maxFutureSkewSeconds":5,
                 "sites":{"JEONGNEUNG":[{"latitude":37.0,"longitude":127.0,"radiusMeters":150}]}}
                """));
        }
        JsonNode presence=readOptional(env,"doggabi.ai.presence.config",mapper);
        if(internalIntegration && presence==null)
            throw new IllegalStateException("AI integration requires an explicit presence configuration");
        return new AiPresencePolicy(presence);
    }
    /** Server-wide limits sized below the shared provider quota; per-member limits stay in AiSettings. */
    @Bean AiProviderGuard aiProviderGuard(Environment env,Clock clock) {
        return new AiProviderGuard(env.getProperty("doggabi.ai.provider.primary","openai"),
                new AiProviderGuard.Limits(env.getProperty("doggabi.ai.provider.questions-per-minute",Integer.class,6),
                        env.getProperty("doggabi.ai.provider.questions-per-day",Integer.class,200),
                        env.getProperty("doggabi.ai.provider.failure-threshold",Integer.class,3),
                        java.time.Duration.ofSeconds(env.getProperty("doggabi.ai.provider.open-seconds",Integer.class,30)),
                        java.time.Duration.ofSeconds(env.getProperty("doggabi.ai.provider.rate-limited-seconds",Integer.class,60))),
                clock);
    }
    @Bean @ConditionalOnMissingBean(RagGateway.class)
    RagGateway aiRagGateway(Environment env,JsonMapper mapper,AiSiteContents sites,AiProviderGuard guard) {
        return switch(env.getProperty("doggabi.ai.rag.mode","disabled")) {
            case "fixture" -> {
                if(!demo(env)) throw new IllegalStateException("Synthetic RAG requires the guarded ai-demo profile");
                guardDemo(env);yield new FixtureRagGateway(mapper);
            }
            case "process" -> new ProcessRagGateway(env.getRequiredProperty("doggabi.ai.rag.python"),
                    env.getRequiredProperty("doggabi.ai.rag.worker"),mapper,
                    env.getProperty("doggabi.ai.rag.context-supported",Boolean.class,false),sites.environments(),guard);
            case "disabled" -> new RagGateway() {
                public boolean ready() {return false;}
                public Execution execute(Input input) {throw new AiException(503,"AI_CONTENT_NOT_READY");}
            };
            default -> throw new IllegalStateException("Unknown AI RAG transport mode");
        };
    }
    @Bean @Profile("ai-demo")
    ApplicationRunner aiDemoData(Environment env,JdbcTemplate jdbc) {
        guardDemo(env);
        return args->{
            jdbc.update("INSERT OR IGNORE INTO users(uid,nickname,provider,terms_version,agreed_at,age_confirmed,status) VALUES('ai-demo-user','AI demo','email','fixture',strftime('%Y-%m-%dT%H:%M:%SZ','now'),1,'active')");
            jdbc.update("INSERT OR IGNORE INTO stories(story_id,site_id,seq,title,script) VALUES('demo-jeongneung-story','JEONGNEUNG',999,'합성 연동 테스트','합성 연동 테스트 전용 콘텐츠')");
        };
    }
    private JsonNode readOptional(Environment env,String key,JsonMapper mapper) throws java.io.IOException {
        String name=env.getProperty(key,"");
        if(name.isBlank()) return null;
        Path path=Path.of(name);
        if(!path.isAbsolute() || !Files.isRegularFile(path)) throw new IllegalStateException("AI configuration file requires an existing absolute path");
        return mapper.readTree(Files.readString(path));
    }
}
