package kr.doggabi.server.member;

import kr.doggabi.server.auth.CurrentMember;
import kr.doggabi.server.auth.TokenVerifier;
import kr.doggabi.server.auth.VerifiedToken;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.springframework.test.context.bean.override.convention.TestBean;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Import(MemberApiTests.ProbeController.class)
class MemberApiTests {

	private static final String TERMS = "draft-2026-11";

	@DynamicPropertySource
	static void dbPath(DynamicPropertyRegistry registry) throws IOException {
		Path dir = Files.createDirectories(Path.of("build", "test-db").toAbsolutePath());
		registry.add("doggabi.db.path", () -> dir.resolve(UUID.randomUUID() + ".db").toString());
	}

	/** 개인 기능 API의 공통 인증 판정(@CurrentMember)을 확인하기 위한 테스트용 엔드포인트. */
	@RestController
	static class ProbeController {
		@GetMapping("/api/v1/test/personal")
		String personal(@CurrentMember Member member) {
			return member.uid();
		}
	}

	@MockitoBean
	TokenVerifier tokenVerifier;
	@TestBean
	Clock clock;

	static Clock clock() {
		return Clock.fixed(Instant.parse("2026-11-15T15:00:00Z"), ZoneOffset.UTC);
	}

	@Autowired
	MockMvc mvc;

	@Autowired
	JdbcTemplate jdbc;

	@BeforeEach
	void cleanUsers() {
		jdbc.update("DELETE FROM users");
		given(tokenVerifier.verify(anyString())).willThrow(new TokenVerifier.InvalidTokenException("bad", null));
	}

	private void token(String raw, VerifiedToken token) {
		// 기본 스텁(모든 토큰 거절)을 호출하지 않도록 willReturn(...).given(...) 형태로 덮어쓴다.
		willReturn(token).given(tokenVerifier).verify(raw);
	}

	private static VerifiedToken emailUser(String uid, boolean verified) {
		return new VerifiedToken(uid, uid + "@example.com", verified, VerifiedToken.PROVIDER_EMAIL, null);
	}

	private static VerifiedToken googleUser(String uid, String name) {
		return new VerifiedToken(uid, uid + "@gmail.com", true, VerifiedToken.PROVIDER_GOOGLE, name);
	}

	private static String body(String nickname, boolean age, boolean service, boolean privacy,
			boolean location, boolean notification, String terms) {
		String nick = nickname == null ? "null" : "\"" + nickname + "\"";
		return """
				{"nickname":%s,"termsVersion":"%s","ageConfirmed":%b,"serviceTermsAgreed":%b,
				 "privacyAgreed":%b,"locationAgreed":%b,"notificationAgreed":%b}"""
				.formatted(nick, terms, age, service, privacy, location, notification);
	}

	private ResultActions register(String raw, String json) throws Exception {
		return mvc.perform(post("/api/v1/members").header("Authorization", "Bearer " + raw)
				.contentType(MediaType.APPLICATION_JSON).content(json));
	}

	private ResultActions me(String raw) throws Exception {
		return mvc.perform(get("/api/v1/members/me").header("Authorization", "Bearer " + raw));
	}

	@Test
	void meetingDaysUsesRegistrationDateAndKoreanMidnight() throws Exception {
		token("meeting", googleUser("meeting-user", "마실"));
		register("meeting", body(null, true, true, true, false, false, TERMS))
				.andExpect(status().isCreated());
		jdbc.update("UPDATE users SET created_at = ? WHERE uid = ?", "2026-11-15T15:00:00Z", "meeting-user");
		me("meeting").andExpect(status().isOk()).andExpect(jsonPath("$.meetingDays").value(1));
		jdbc.update("UPDATE users SET created_at = ? WHERE uid = ?", "2026-11-15T14:59:59Z", "meeting-user");
		me("meeting").andExpect(status().isOk()).andExpect(jsonPath("$.meetingDays").value(2));
	}

	@Test
	void previousAnonymousTokenCannotUseMemberPrivilegesAfterRegistration() throws Exception {
		token("member", googleUser("same-user", "마실"));
		register("member", body(null, true, true, true, false, false, TERMS)).andExpect(status().isCreated());
		token("old-anonymous", new VerifiedToken("same-user", null, false, null, null));
		mvc.perform(get("/api/v1/test/personal").header("Authorization", "Bearer old-anonymous"))
				.andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("AUTH_PROVIDER_UNSUPPORTED"));
		me("old-anonymous").andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("AUTH_PROVIDER_UNSUPPORTED"));
		me("member").andExpect(status().isOk());
	}

	@Test
	void verificationOutageIsRetryableAndDoesNotCreateMember() throws Exception {
		org.mockito.BDDMockito.willThrow(new TokenVerifier.VerificationUnavailableException(null))
				.given(tokenVerifier).verify("outage");
		register("outage", body("마실", true, true, true, false, false, TERMS))
				.andExpect(status().isServiceUnavailable())
				.andExpect(jsonPath("$.code").value("AUTH_VERIFICATION_UNAVAILABLE"))
				.andExpect(jsonPath("$.retryable").value(true));
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users", Integer.class)).isZero();
	}

	@Test
	void requestsWithoutValidTokenAreRejected() throws Exception {
		mvc.perform(get("/api/v1/members/me"))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("AUTH_REQUIRED"))
				.andExpect(jsonPath("$.retryable").value(false));
		me("forged").andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("AUTH_REQUIRED"));
		mvc.perform(get("/api/v1/members/me").header("Authorization", "Basic abc"))
				.andExpect(status().isUnauthorized());
	}

	@Test
	void emailSignUpStoresConsentsOnceAndLooksUpByUid() throws Exception {
		token("t1", emailUser("u1", false));

		register("t1", body("마실친구", true, true, true, false, true, TERMS))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.uid").value("u1"))
				.andExpect(jsonPath("$.provider").value("email"))
				.andExpect(jsonPath("$.emailVerified").value(false))
				.andExpect(jsonPath("$.termsVersion").value(TERMS))
				.andExpect(jsonPath("$.consents.location").value(false))
				.andExpect(jsonPath("$.consents.notification").value(true));

		// 재시도·재로그인: 같은 UID면 회원 행·동의를 바꾸지 않는다
		register("t1", body("다른이름", true, true, true, true, false, TERMS))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.nickname").value("마실친구"))
				.andExpect(jsonPath("$.consents.location").value(false));
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users", Integer.class)).isEqualTo(1);
		assertThat(jdbc.queryForObject("SELECT age_confirmed FROM users WHERE uid = 'u1'", Integer.class)).isEqualTo(1);

		me("t1").andExpect(status().isOk()).andExpect(jsonPath("$.nickname").value("마실친구"));
	}

	@Test
	void registrationRequiresAllRequiredConsentsAndCurrentTerms() throws Exception {
		token("t1", emailUser("u1", true));

		register("t1", body("마실", true, true, false, true, true, TERMS))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("MEMBER_CONSENT_REQUIRED"));
		register("t1", body("마실", true, true, true, false, false, "old-terms"))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("MEMBER_TERMS_OUTDATED"));
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users", Integer.class)).isZero();
	}

	@Test
	void nicknameMustBeOneToTwelveCharacters() throws Exception {
		token("t1", emailUser("u1", true));

		register("t1", body("가나다라마바사아자차카타파", true, true, true, false, false, TERMS))   // 13자
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("MEMBER_NICKNAME_INVALID"));
		register("t1", body("   ", true, true, true, false, false, TERMS))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("MEMBER_NICKNAME_INVALID"));
		register("t1", body("가나다라마바사아자차카타", true, true, true, false, false, TERMS))     // 12자
				.andExpect(status().isCreated());
	}

	@Test
	void googleSignUpUsesAccountNameWhenNicknameIsEmpty() throws Exception {
		token("g1", googleUser("google-1", "아주아주긴구글계정이름입니다"));   // 14자 → 앞 12자
		token("g2", googleUser("google-2", null));

		register("g1", body(null, true, true, true, true, true, TERMS))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.provider").value("google"))
				.andExpect(jsonPath("$.nickname").value("아주아주긴구글계정이름입"));
		register("g2", body(null, true, true, true, false, false, TERMS))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.nickname").value("마실친구"));
	}

	@Test
	void unsupportedProviderCannotRegister() throws Exception {
		token("a1", new VerifiedToken("anon", null, false, null, null));

		register("a1", body("마실", true, true, true, false, false, TERMS))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("AUTH_PROVIDER_UNSUPPORTED"));
	}

	@Test
	void unregisteredUserIsAskedToFinishConsent() throws Exception {
		token("t1", googleUser("google-1", "마실"));

		me("t1").andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("AUTH_REGISTRATION_REQUIRED"));
	}

	@Test
	void personalApiChecksRegistrationEmailVerificationAndDeletion() throws Exception {
		token("unverified", emailUser("u1", false));
		token("verified", emailUser("u1", true));
		token("stranger", googleUser("google-9", "남"));

		mvc.perform(get("/api/v1/test/personal").header("Authorization", "Bearer stranger"))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("AUTH_REGISTRATION_REQUIRED"));

		register("unverified", body("마실", true, true, true, false, false, TERMS)).andExpect(status().isCreated());
		mvc.perform(get("/api/v1/test/personal").header("Authorization", "Bearer unverified"))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("AUTH_EMAIL_NOT_VERIFIED"));
		mvc.perform(get("/api/v1/test/personal").header("Authorization", "Bearer verified"))
				.andExpect(status().isOk());

		jdbc.update("UPDATE users SET status = 'deletion_pending' WHERE uid = 'u1'");
		mvc.perform(get("/api/v1/test/personal").header("Authorization", "Bearer verified"))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("AUTH_ACCOUNT_DELETING"));
		me("verified").andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("AUTH_ACCOUNT_DELETING"));
	}
	@Test
	void profilePersistsNicknameAndImageForOwnerAndCanClearImage() throws Exception {
		token("profile", googleUser("profile-user", "마실"));
		register("profile", body(null, true, true, true, false, false, TERMS))
				.andExpect(status().isCreated());
		var pixels = new java.awt.image.BufferedImage(16, 16, java.awt.image.BufferedImage.TYPE_INT_RGB);
		var bytes = new java.io.ByteArrayOutputStream();
		javax.imageio.ImageIO.write(pixels, "JPEG", bytes);
		String image = java.util.Base64.getEncoder().encodeToString(bytes.toByteArray());
		String path = "/api/v1/members/me/profile";
		mvc.perform(put(path).header("Authorization", "Bearer profile").contentType(MediaType.APPLICATION_JSON)
						.content("{\"nickname\":\"여행친구\",\"imageBase64\":\"" + image + "\"}"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.imageBase64").isString());
		me("profile").andExpect(jsonPath("$.nickname").value("여행친구"));
		mvc.perform(get(path).header("Authorization", "Bearer profile"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.imageBase64").isString());
		mvc.perform(get(path)).andExpect(status().isUnauthorized());
		mvc.perform(put(path).header("Authorization", "Bearer profile").contentType(MediaType.APPLICATION_JSON)
						.content("{\"nickname\":\"여행친구\",\"imageBase64\":\"aW52YWxpZA==\"}"))
				.andExpect(status().isBadRequest());
		mvc.perform(put(path).header("Authorization", "Bearer profile").contentType(MediaType.APPLICATION_JSON)
						.content("{\"nickname\":\"여행친구\",\"imageBase64\":null}"))
				.andExpect(status().isOk());
		assertThat(jdbc.queryForObject("SELECT profile_image IS NULL FROM users WHERE uid = ?",
				Integer.class, "profile-user")).isEqualTo(1);
	}


	@Test
	void locationConsentCanBeGivenAndWithdrawnAfterSignUp() throws Exception {
		token("loc", googleUser("loc-user", "마실"));
		register("loc", body(null, true, true, true, false, false, TERMS))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.consents.location").value(false));
		String path = "/api/v1/members/me/consents/location";

		mvc.perform(put(path).header("Authorization", "Bearer loc").contentType(MediaType.APPLICATION_JSON)
						.content("{\"agreed\":true}"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.location").value(true));
		me("loc").andExpect(jsonPath("$.consents.location").value(true));

		mvc.perform(put(path).header("Authorization", "Bearer loc").contentType(MediaType.APPLICATION_JSON)
						.content("{\"agreed\":false}"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.location").value(false));
		me("loc").andExpect(jsonPath("$.consents.location").value(false));

		mvc.perform(put(path).header("Authorization", "Bearer loc").contentType(MediaType.APPLICATION_JSON)
						.content("{}"))
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("REQUEST_INVALID"));
		mvc.perform(put(path).contentType(MediaType.APPLICATION_JSON).content("{\"agreed\":true}"))
				.andExpect(status().isUnauthorized());

		jdbc.update("UPDATE users SET status = 'deletion_pending' WHERE uid = 'loc-user'");
		mvc.perform(put(path).header("Authorization", "Bearer loc").contentType(MediaType.APPLICATION_JSON)
						.content("{\"agreed\":true}"))
				.andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("AUTH_ACCOUNT_DELETING"));
		assertThat(jdbc.queryForObject("SELECT consent_location FROM users WHERE uid = 'loc-user'", Integer.class))
				.isZero();
	}

}
