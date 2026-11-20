package kr.doggabi.masil.auth;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.Nullable;

import com.google.firebase.auth.FirebaseAuthInvalidUserException;
import com.google.firebase.auth.FirebaseUser;

import org.json.JSONException;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import kr.doggabi.masil.BuildConfig;

/**
 * 서버 회원 API. 회원 등록(가입 동의 저장)과 내 회원 정보 조회로 로그인 뒤 갈 화면을 정한다.
 * 요청마다 Firebase ID 토큰을 Authorization: Bearer로 보내며, 로그에는 토큰·본문을 남기지 않는다.
 * 결과는 메인 스레드에서 전달한다.
 */
public final class MemberApi {

	private static final String TAG = "MemberApi";
	private static final String PATH = "/api/v1/members";
	private static final int CONNECT_TIMEOUT_MS = 4_000;
	private static final int READ_TIMEOUT_MS = 5_000;

	private static final ExecutorService executor = Executors.newSingleThreadExecutor();
	private static final Handler main = new Handler(Looper.getMainLooper());

	public enum Outcome {
		/** 기존 회원 (조회 성공 또는 이미 등록됨) */
		OK,
		/** 이번 요청으로 새로 등록 */
		CREATED,
		/** Firebase 로그인은 했지만 가입 동의 전 → 동의 시트 */
		REGISTRATION_REQUIRED,
		/** 삭제 요청이 접수된 계정 → 로그아웃 */
		ACCOUNT_DELETING,
		/** 토큰을 믿을 수 없음 → 로그아웃 후 다시 로그인 */
		AUTH_REQUIRED,
		REAUTHENTICATION_REQUIRED,
		/** Google·이메일 외 로그인 */
		PROVIDER_UNSUPPORTED,
		/** 앱 약관 버전이 서버와 다름 → 업데이트 안내 */
		TERMS_OUTDATED,
		/** 동의·닉네임 등 요청 값 오류 (앱 검사와 서버 검사가 어긋난 경우) */
		INVALID_REQUEST,
		/** 서버에 닿지 못함 */
		NETWORK,
		/** 서버 오류·알 수 없는 응답 */
		SERVER_ERROR,
		/** 서버 주소가 설정되지 않은 빌드 */
		NOT_CONFIGURED,
		OTP_UNAVAILABLE,
		OTP_INVALID,
		OTP_RATE_LIMITED
	}

	public static final class Member {
		public final String uid;
		public final String nickname;
		public final String provider;
		public final boolean emailVerified;
		public final String status;
		public final long meetingDays;

		public Member(String uid, String nickname, String provider, boolean emailVerified, String status,
					  long meetingDays) {
			this.uid = uid;
			this.nickname = nickname;
			this.provider = provider;
			this.emailVerified = emailVerified;
			this.status = status;
			this.meetingDays = meetingDays;
		}
	}

	public static final class Result {
		public final Outcome outcome;
		@Nullable
		public final Member member;
		@Nullable final String actionCode;

		Result(Outcome outcome, @Nullable Member member) {
			this(outcome, member, null);
		}

		Result(Outcome outcome, @Nullable Member member, @Nullable String actionCode) {
			this.outcome = outcome;
			this.member = member;
			this.actionCode = actionCode;
		}

		public boolean isMember() {
			return outcome == Outcome.OK || outcome == Outcome.CREATED;
		}
	}

	public interface Callback {
		void onResult(Result result);
	}

	private MemberApi() {
	}

	/** 내 회원 정보 조회. 미등록이면 REGISTRATION_REQUIRED. */
	public static void me(FirebaseUser user, Callback callback) {
		withToken(user, callback, token -> request("GET", PATH + "/me", token, null));
	}

	/**
	 * 회원 등록. 같은 계정으로 다시 보내도 서버는 기존 정보를 그대로 둔다.
	 *
	 * @param nickname null이면 서버가 Google 계정 이름을 쓴다 (Google 가입 전용)
	 */
	public static void register(FirebaseUser user, @Nullable String nickname, Consents consents, Callback callback) {
		String body;
		try {
			body = MemberJson.registrationBody(nickname, consents);
		} catch (JSONException e) {
			callback.onResult(new Result(Outcome.INVALID_REQUEST, null));
			return;
		}
		withToken(user, callback, token -> request("POST", PATH, token, body));
	}

	private static final String EMAIL_VERIFICATION = PATH + "/me/email-verification/";

	static void claimSignupEmail(FirebaseUser user, String challenge, String proof, Callback callback) {
		withToken(user, callback, token -> request("POST", SignupEmailApi.PATH + "claim", token,
				SignupEmailApi.json("challengeId", challenge, "proof", proof)));
	}

	static void emailCodeAvailability(FirebaseUser user, Callback callback) {
		withToken(user, callback, token -> request("GET", EMAIL_VERIFICATION + "availability", token, null));
	}

	static void sendEmailCode(FirebaseUser user, Callback callback) {
		withToken(user, callback, token -> request("POST", EMAIL_VERIFICATION + "send", token, "{}"));
	}

	static void confirmEmailCode(FirebaseUser user, String code, Callback callback) {
		if (!code.matches("[0-9]{6}")) {
			callback.onResult(new Result(Outcome.OTP_INVALID, null));
			return;
		}
		withToken(user, callback, token -> request("POST", EMAIL_VERIFICATION + "confirm",
				token, "{\"code\":\"" + code + "\"}"));
	}

	public static void requestDeletion(FirebaseUser user, Callback callback) {
        withToken(user, callback, true, token -> request("POST", PATH + "/me/deletion-requests", token, "{}"));
    }

    static void cancelDeletion(FirebaseUser user, Callback callback) {
        withToken(user, callback, true, token -> request("POST", PATH + "/me/deletion-requests/cancel", token, null));
    }

    private interface Call {
		Result run(String token) throws IOException;
	}

	private static void withToken(FirebaseUser user, Callback callback, Call call) {
        withToken(user, callback, false, call);
    }

    private static void withToken(FirebaseUser user, Callback callback, boolean forceRefresh, Call call) {
		if (BuildConfig.API_BASE_URL.isEmpty()) {
			callback.onResult(new Result(Outcome.NOT_CONFIGURED, null));
			return;
		}
		user.getIdToken(forceRefresh).addOnCompleteListener(task -> {
			if (!task.isSuccessful() || task.getResult() == null || task.getResult().getToken() == null) {
				Outcome outcome = task.getException() instanceof FirebaseAuthInvalidUserException
                        ? Outcome.AUTH_REQUIRED : Outcome.NETWORK;
                callback.onResult(new Result(outcome, null));
				return;
			}
			String token = task.getResult().getToken();
			executor.execute(() -> {
				Result result;
				try {
					result = call.run(token);
                    if (result.member != null && !user.getUid().equals(result.member.uid)) {
                        result = new Result(Outcome.AUTH_REQUIRED, null);
                    }
				} catch (IOException e) {
					Log.w(TAG, "member request failed: " + e.getClass().getSimpleName());
					result = new Result(Outcome.NETWORK, null);
				}
				Result delivered = result;
				main.post(() -> callback.onResult(delivered));
			});
		});
	}

	private static Result request(String method, String path, String token, @Nullable String json) throws IOException {
		HttpURLConnection connection = (HttpURLConnection) new URL(BuildConfig.API_BASE_URL + path).openConnection();
		try {
			connection.setRequestMethod(method);
			connection.setInstanceFollowRedirects(false); // 인증 헤더가 다른 주소로 가지 않게 한다.
			connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
			connection.setReadTimeout(READ_TIMEOUT_MS);
			connection.setRequestProperty("Authorization", "Bearer " + token);
			connection.setRequestProperty("Accept", "application/json");
			if (json != null) {
				byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
				connection.setDoOutput(true);
				connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
				connection.setFixedLengthStreamingMode(bytes.length);
				try (OutputStream out = connection.getOutputStream()) {
					out.write(bytes);
				}
			}
			int code = connection.getResponseCode();
			InputStream stream = code >= 400 ? connection.getErrorStream() : connection.getInputStream();
			String body = stream == null ? "" : readAll(stream);
			if (path.startsWith(EMAIL_VERIFICATION) || path.equals(SignupEmailApi.PATH + "claim")) {
				if (code == 204) return new Result(Outcome.OK, null);
				if (code == 404 || code == 501) return new Result(Outcome.OTP_UNAVAILABLE, null);
				if (code == 400) return new Result(Outcome.OTP_INVALID, null);
				if (code == 429) return new Result(Outcome.OTP_RATE_LIMITED, null);
				if (code == 200) {
					try {
						String action = new org.json.JSONObject(body).getString("actionCode");
						if (!action.isBlank()) return new Result(Outcome.OK, null, action);
					} catch (JSONException ignored) {
						return new Result(Outcome.SERVER_ERROR, null);
					}
				}
				return new Result(MemberJson.outcomeOf(code, body), null);
			}

			if (code == 202 && path.endsWith("/deletion-requests")) {
                try {
                    if (!"accepted".equals(new org.json.JSONObject(body).getString("status"))) return new Result(Outcome.SERVER_ERROR,null);
                    return new Result(Outcome.OK,null);
                } catch (JSONException e) { return new Result(Outcome.SERVER_ERROR,null); }
            }
            if (code >= 200 && code < 300) {
				try {
					Member member = MemberJson.parseMember(body);
					return new Result(code == 201 ? Outcome.CREATED : Outcome.OK, member);
				} catch (JSONException e) {
					return new Result(Outcome.SERVER_ERROR, null);
				}
			}
			return new Result(MemberJson.outcomeOf(code, body), null);
		} finally {
			connection.disconnect();
		}
	}

	/** minSdk 29: InputStream.readAllBytes()는 API 33부터라 직접 읽는다. */
	static String readAll(InputStream in) throws IOException {
		try (InputStream input = in) {
			ByteArrayOutputStream out = new ByteArrayOutputStream();
			byte[] buffer = new byte[4096];
			int n;
			while ((n = input.read(buffer)) > 0) {
				out.write(buffer, 0, n);
			}
			return out.toString(StandardCharsets.UTF_8.name());
		}
	}
}
