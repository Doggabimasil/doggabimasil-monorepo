package kr.doggabi.masil.auth;

import org.json.JSONException;
import org.json.JSONObject;

/** 회원 API(/api/v1/members) 요청·응답 JSON. Android 의존 없이 단위 테스트한다. */
public final class MemberJson {

	private MemberJson() {
	}

	/**
	 * 가입 동의 본문. 필수 3개는 동의한 경우에만 보내므로 항상 true다.
	 *
	 * @param nickname null이면 보내지 않는다(Google 가입: 서버가 Google 계정 이름을 쓴다)
	 */
	public static String registrationBody(String nickname, Consents consents) throws JSONException {
		JSONObject body = new JSONObject();
		if (nickname != null) {
			body.put("nickname", nickname);
		}
		body.put("termsVersion", Consents.TERMS_VERSION);
		body.put("ageConfirmed", true);
		body.put("serviceTermsAgreed", true);
		body.put("privacyAgreed", true);
		body.put("locationAgreed", consents.location);
		body.put("notificationAgreed", consents.notification);
		return body.toString();
	}

	public static MemberApi.Member parseMember(String json) throws JSONException {
		JSONObject root = new JSONObject(json);
		return new MemberApi.Member(root.getString("uid"), root.getString("nickname"),
				root.getString("provider"), root.optBoolean("emailVerified", false), root.getString("status"),
				root.optLong("meetingDays", 0));
	}

	/** 회원 응답의 위치기반서비스 이용약관 동의(consents.location). 값이 없으면 null. */
	public static Boolean locationAgreed(String json) {
		try {
			JSONObject consents = new JSONObject(json).optJSONObject("consents");
			return consents == null || !consents.has("location") ? null : consents.getBoolean("location");
		} catch (JSONException | NullPointerException invalid) {
			return null;
		}
	}

	/** 실패 응답(HTTP 상태 + {code, ...})을 앱이 처리할 결과로 바꾼다. */
	public static MemberApi.Outcome outcomeOf(int httpStatus, String body) {
		String code = null;
		try {
			code = new JSONObject(body).optString("code", null);
		} catch (JSONException | NullPointerException ignored) {
			// 서버 앞단(프록시 등)의 HTML 오류 페이지는 상태 코드로만 판단한다.
		}
		if (code != null) {
			switch (code) {
				case "AUTH_REAUTHENTICATION_REQUIRED":
					return MemberApi.Outcome.REAUTHENTICATION_REQUIRED;
				case "AUTH_REQUIRED":
					return MemberApi.Outcome.AUTH_REQUIRED;
				case "AUTH_REGISTRATION_REQUIRED":
					return MemberApi.Outcome.REGISTRATION_REQUIRED;
				case "AUTH_ACCOUNT_DELETING":
					return MemberApi.Outcome.ACCOUNT_DELETING;
				case "AUTH_PROVIDER_UNSUPPORTED":
					return MemberApi.Outcome.PROVIDER_UNSUPPORTED;
				case "MEMBER_TERMS_OUTDATED":
					return MemberApi.Outcome.TERMS_OUTDATED;
				case "MEMBER_CONSENT_REQUIRED":
				case "MEMBER_NICKNAME_INVALID":
				case "REQUEST_INVALID":
					return MemberApi.Outcome.INVALID_REQUEST;
				default:
					break;
			}
		}
		if (httpStatus == 401) {
			return MemberApi.Outcome.AUTH_REQUIRED;
		}
		return MemberApi.Outcome.SERVER_ERROR;
	}
}
