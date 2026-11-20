package kr.doggabi.server.deletion;
import kr.doggabi.server.auth.*;
import kr.doggabi.server.voice.VoiceService;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.*;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import java.nio.file.*;
import java.time.*;
import java.util.UUID;
import static org.mockito.BDDMockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
@SpringBootTest(properties="doggabi.deletion.initial-delay-ms=3600000") @AutoConfigureMockMvc
class DeletionApiTests {
 @DynamicPropertySource static void db(DynamicPropertyRegistry r) throws Exception {
  Path dir=Files.createDirectories(Path.of("build","test-db").toAbsolutePath());
  String path=dir.resolve(UUID.randomUUID()+".db").toString();r.add("doggabi.db.path",()->path);
 }
 @Autowired MockMvc mvc; @Autowired JdbcTemplate jdbc; @Autowired DeletionWorker worker;
 @MockitoBean TokenVerifier verifier; @MockitoBean IdentityDeletion identity;
 @MockitoBean Clock clock;
 @MockitoBean VoiceService voiceService;
 private final Instant now = Instant.parse("2026-11-07T12:00:00Z");

 @BeforeEach void setup() {
  given(clock.instant()).willReturn(now);
  jdbc.update("DELETE FROM users");jdbc.update("DELETE FROM account_deletions");
  jdbc.update("INSERT INTO users(uid,nickname,provider,terms_version,agreed_at) VALUES ('a','A','email','draft-2026-11','2026-11-01T00:00:00Z'),('b','B','google','draft-2026-11','2026-11-01T00:00:00Z')");
  given(verifier.verify(anyString())).willThrow(new TokenVerifier.InvalidTokenException("invalid",null));
  willReturn(new VerifiedToken("a","a@example.com",false,"email",null,now.getEpochSecond())).given(verifier).verify("fresh");
  willReturn(new VerifiedToken("a","a@example.com",true,"email",null,now.minusSeconds(600).getEpochSecond())).given(verifier).verify("old");
 }
 @Test void requiresFreshIdentityAndDoesNotTrustBodyUid() throws Exception {
  mvc.perform(post("/api/v1/members/me/deletion-requests")).andExpect(status().isUnauthorized());
  mvc.perform(post("/api/v1/members/me/deletion-requests").header("Authorization","Bearer old"))
   .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("AUTH_REAUTHENTICATION_REQUIRED"));
  mvc.perform(post("/api/v1/members/me/deletion-requests").header("Authorization","Bearer fresh").contentType("application/json").content("{\"uid\":\"b\"}"))
   .andExpect(status().isAccepted()).andExpect(jsonPath("$.status").value("accepted"));
  assertThat(jdbc.queryForObject("SELECT status FROM users WHERE uid='b'",String.class)).isEqualTo("active");
  assertThat(jdbc.queryForObject("SELECT status FROM users WHERE uid='a'",String.class)).isEqualTo("deletion_pending");
 }
 @Test void retryPreservesDeadlineAndImmediatelyBlocksAccess() throws Exception {
  request();String first=jdbc.queryForObject("SELECT requested_at FROM account_deletions WHERE uid='a'",String.class);
  request();assertThat(jdbc.queryForObject("SELECT requested_at FROM account_deletions WHERE uid='a'",String.class)).isEqualTo(first);
  mvc.perform(get("/api/v1/members/me").header("Authorization","Bearer fresh")).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("AUTH_ACCOUNT_DELETING"));
  mvc.perform(post("/api/v1/members").header("Authorization","Bearer fresh").contentType("application/json").content("{}"))
   .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("AUTH_ACCOUNT_DELETING"));
 }
 @Test void deletionPendingAccountCannotRequestSpeech() throws Exception {
  request();
  mvc.perform(post("/api/v1/voice/speech").header("Authorization", "Bearer fresh")
      .contentType("application/json").content("""
          {"siteId":"JEONGNEUNG","text":"정릉입니다."}
          """))
      .andExpect(status().isForbidden())
      .andExpect(jsonPath("$.code").value("AUTH_ACCOUNT_DELETING"));
  then(voiceService).shouldHaveNoInteractions();
 }
 @Test void externalFailureIsRetriedAndDeletesOnlyOwnedData() throws Exception {
  jdbc.update("INSERT OR IGNORE INTO stories(story_id,site_id,seq,title,script) VALUES ('deletion-test','JEONGNEUNG',999,'test','test')");
  for(String uid:new String[]{"a","b"}) {
   jdbc.update("INSERT INTO collection(uid,story_id) VALUES (?,'deletion-test')",uid);
   jdbc.update("INSERT INTO chat_summaries(uid,story_id,summary) VALUES (?,'deletion-test','summary')",uid);
   jdbc.update("INSERT INTO reports(uid,site_id,answer_text,reason) VALUES (?,'JEONGNEUNG','answer','etc')",uid);
   jdbc.update("INSERT INTO signup_email_challenges(id,address_key,code_digest,issued_at,attempts_left,claimed_uid) VALUES (?,X'01',X'02',0,0,?)","challenge-"+uid,uid);
  }
  request();
  given(clock.instant()).willReturn(now.plus(Duration.ofDays(7)));
  willThrow(new RuntimeException("outage")).given(identity).delete("a");worker.run();
  assertThat(jdbc.queryForObject("SELECT completed_at FROM account_deletions WHERE uid='a'",String.class)).isNull();
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM collection WHERE uid='a'",Integer.class)).isEqualTo(1);
  willDoNothing().given(identity).delete("a");worker.run();
  for(String table:new String[]{"users","collection","chat_summaries","reports"}) {
   assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM "+table+" WHERE uid='a'",Integer.class)).isZero();
   assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM "+table+" WHERE uid='b'",Integer.class)).isEqualTo(1);
  }
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM signup_email_challenges WHERE claimed_uid='a'",Integer.class)).isZero();
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM signup_email_challenges WHERE claimed_uid='b'",Integer.class)).isEqualTo(1);
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM stories WHERE story_id='deletion-test'",Integer.class)).isEqualTo(1);
  mvc.perform(post("/api/v1/members").header("Authorization","Bearer fresh").contentType("application/json").content("{}"))
   .andExpect(status().isForbidden());
 }
 @Test void onlyMatchingUidCanCancelDuringGracePeriod() throws Exception {
  request();
  worker.run();
  then(identity).shouldHaveNoInteractions();
  willReturn(new VerifiedToken("b", "a@example.com", true, "google", null, now.getEpochSecond()))
      .given(verifier).verify("other");
  mvc.perform(post("/api/v1/members/me/deletion-requests/cancel")
      .header("Authorization", "Bearer other").contentType("application/json").content("{\"uid\":\"a\"}"))
      .andExpect(status().isConflict());
  mvc.perform(post("/api/v1/members/me/deletion-requests/cancel")
      .header("Authorization", "Bearer old")).andExpect(status().isUnauthorized());
  mvc.perform(post("/api/v1/members/me/deletion-requests/cancel")
      .header("Authorization", "Bearer fresh")).andExpect(status().isOk())
      .andExpect(jsonPath("$.uid").value("a")).andExpect(jsonPath("$.status").value("active"));
  given(clock.instant()).willReturn(now.plus(Duration.ofDays(8)));
  worker.run();
  then(identity).shouldHaveNoInteractions();
 }

 @Test void cannotCancelAtDeadlineOrAfterDeletion() throws Exception {
  request();
  Instant deadline = now.plus(Duration.ofDays(7));
  given(clock.instant()).willReturn(deadline);
  willReturn(new VerifiedToken("a", "a@example.com", true, "email", null, deadline.getEpochSecond()))
      .given(verifier).verify("renewed");
  mvc.perform(post("/api/v1/members/me/deletion-requests/cancel")
      .header("Authorization", "Bearer renewed")).andExpect(status().isForbidden());
  worker.run();
  then(identity).should().delete("a");
  mvc.perform(post("/api/v1/members/me/deletion-requests/cancel")
      .header("Authorization", "Bearer renewed")).andExpect(status().isForbidden());
 }

 @Test void webRouteAndMissingConfigurationAreExplicit() throws Exception {
  mvc.perform(get("/account-deletion.html")).andExpect(status().isOk());
  mvc.perform(get("/account-deletion/config")).andExpect(status().isServiceUnavailable());
 }
 private void request() throws Exception {
  mvc.perform(post("/api/v1/members/me/deletion-requests").header("Authorization","Bearer fresh"))
   .andExpect(status().isAccepted());
 }
}
