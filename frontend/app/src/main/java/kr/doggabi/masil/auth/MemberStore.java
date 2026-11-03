package kr.doggabi.masil.auth;

import android.content.Context;
import android.content.SharedPreferences;

import java.time.Instant;

/**
 * 가입 동의와 닉네임을 기기에 임시 보관한다.
 * 서버 회원 등록 API(토큰 검증 + users 저장)가 생기면 이 값을 서버로 보내고,
 * 동의 여부도 서버 응답으로 판단하도록 바꾼다.
 */
public final class MemberStore {

	private static final String PREFS = "member";

	private MemberStore() {
	}

	public static void save(Context context, String uid, String nickname, String provider, Consents consents) {
		prefs(context).edit()
				.putString(uid + ".nickname", nickname)
				.putString(uid + ".provider", provider)
				.putString(uid + ".termsVersion", Consents.TERMS_VERSION)
				.putString(uid + ".agreedAt", Instant.now().toString())
				.putBoolean(uid + ".ageConfirmed", true)
				.putBoolean(uid + ".consentLocation", consents.location)
				.putBoolean(uid + ".consentNotification", consents.notification)
				.apply();
	}

	public static boolean hasConsent(Context context, String uid) {
		return prefs(context).contains(uid + ".agreedAt");
	}

	public static String nickname(Context context, String uid) {
		return prefs(context).getString(uid + ".nickname", null);
	}

	private static SharedPreferences prefs(Context context) {
		return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
	}
}
