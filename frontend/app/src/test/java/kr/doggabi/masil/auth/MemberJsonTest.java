package kr.doggabi.masil.auth;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.json.JSONObject;
import org.junit.Test;

public class MemberJsonTest {

	@Test
	public void registrationBodySendsRequiredConsentsAndTermsVersion() throws Exception {
		JSONObject body = new JSONObject(MemberJson.registrationBody("마실친구", new Consents(false, true)));

		assertEquals("마실친구", body.getString("nickname"));
		assertEquals(Consents.TERMS_VERSION, body.getString("termsVersion"));
		assertTrue(body.getBoolean("ageConfirmed"));
		assertTrue(body.getBoolean("serviceTermsAgreed"));
		assertTrue(body.getBoolean("privacyAgreed"));
		assertFalse(body.getBoolean("locationAgreed"));
		assertTrue(body.getBoolean("notificationAgreed"));
	}

	@Test
	public void googleRegistrationOmitsNicknameSoServerUsesAccountName() throws Exception {
		JSONObject body = new JSONObject(MemberJson.registrationBody(null, new Consents(false, false)));

		assertFalse(body.has("nickname"));
	}

	@Test
	public void parsesMember() throws Exception {
		MemberApi.Member member = MemberJson.parseMember("""
				{"uid":"u1","nickname":"마실","provider":"email","emailVerified":false,"status":"active",
				 "termsVersion":"draft-2026-11","agreedAt":"2026-11-04T00:00:00Z",
				 "consents":{"location":false,"notification":true}}""");

		assertEquals("u1", member.uid);
		assertEquals("마실", member.nickname);
		assertEquals("email", member.provider);
		assertFalse(member.emailVerified);
	}

	@Test
	public void readsLocationConsentFromMemberResponse() {
		assertEquals(Boolean.TRUE, MemberJson.locationAgreed("{\"uid\":\"u1\",\"consents\":{\"location\":true,\"notification\":false}}"));
		assertEquals(Boolean.FALSE, MemberJson.locationAgreed("{\"uid\":\"u1\",\"consents\":{\"location\":false}}"));
		assertNull(MemberJson.locationAgreed("{\"uid\":\"u1\"}"));
		assertNull(MemberJson.locationAgreed("<html>"));
	}

	@Test
	public void mapsServerErrorCodes() {
		assertEquals(MemberApi.Outcome.REGISTRATION_REQUIRED,
				MemberJson.outcomeOf(403, "{\"code\":\"AUTH_REGISTRATION_REQUIRED\"}"));
		assertEquals(MemberApi.Outcome.ACCOUNT_DELETING,
				MemberJson.outcomeOf(403, "{\"code\":\"AUTH_ACCOUNT_DELETING\"}"));
		assertEquals(MemberApi.Outcome.TERMS_OUTDATED,
				MemberJson.outcomeOf(409, "{\"code\":\"MEMBER_TERMS_OUTDATED\"}"));
		assertEquals(MemberApi.Outcome.INVALID_REQUEST,
				MemberJson.outcomeOf(400, "{\"code\":\"MEMBER_NICKNAME_INVALID\"}"));
		assertEquals(MemberApi.Outcome.AUTH_REQUIRED, MemberJson.outcomeOf(401, "<html>"));
		assertEquals(MemberApi.Outcome.SERVER_ERROR, MemberJson.outcomeOf(502, ""));
	}
}
