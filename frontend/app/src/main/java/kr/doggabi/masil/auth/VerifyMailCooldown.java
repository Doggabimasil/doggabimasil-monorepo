package kr.doggabi.masil.auth;

import android.content.Context;

/**
 * 인증 메일 다시 보내기 대기 시간(60초). 화면을 나갔다 다시 로그인해도 유지되도록 계정별로 기기에 저장한다.
 * 앱 재시작 후에도 이어지도록 실제 시각(currentTimeMillis)을 기준으로 한다.
 */
public final class VerifyMailCooldown {

	private static final String PREFS = "verify_mail";
	private static final long COOLDOWN_MILLIS = 60_000;

	private VerifyMailCooldown() {
	}

	/** 인증 메일을 보낸 직후 호출한다. */
	public static void markSent(Context context, String uid) {
		context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
				.putLong(uid, System.currentTimeMillis() + COOLDOWN_MILLIS)
				.apply();
	}

	static boolean hasSent(Context context, String uid) {
		return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).contains(uid);
	}

	/** 다시 보낼 수 있을 때까지 남은 시간. 0이면 바로 보낼 수 있다. */
	public static long remainingMillis(Context context, String uid) {
		long availableAt = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(uid, 0);
		return Math.max(0, availableAt - System.currentTimeMillis());
	}
}
