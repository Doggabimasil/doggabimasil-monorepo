package kr.doggabi.masil.auth;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.credentials.ClearCredentialStateRequest;
import androidx.credentials.CredentialManager;
import androidx.credentials.CredentialManagerCallback;
import androidx.credentials.exceptions.ClearCredentialException;

import com.google.firebase.FirebaseApp;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.auth.UserInfo;

import kr.doggabi.masil.HomeActivity;
import kr.doggabi.masil.R;

/** Firebase 로그인 상태 확인, 로그인 뒤 이동할 화면 결정, 로그아웃. */
public final class AuthSession {

	public static final String PROVIDER_GOOGLE = "google";
	public static final String PROVIDER_EMAIL = "email";

	private AuthSession() {
	}

	/** google-services.json 없이 빌드하면 Firebase가 초기화되지 않는다. */
	public static boolean isConfigured(Context context) {
		return !FirebaseApp.getApps(context).isEmpty();
	}

	@Nullable
	public static FirebaseUser currentUser(Context context) {
		return isConfigured(context) ? FirebaseAuth.getInstance().getCurrentUser() : null;
	}

	public static boolean isEmailUser(FirebaseUser user) {
		for (UserInfo info : user.getProviderData()) {
			if ("password".equals(info.getProviderId())) {
				return true;
			}
		}
		return false;
	}

	/** 이메일 가입자는 인증 메일 확인 전까지 메일 인증 대기 화면, 그 외에는 홈으로 보낸다. */
	public static void routeSignedIn(Activity activity, FirebaseUser user) {
		routeSignedIn(activity, user, null);
	}

	/** @param nickname 서버 회원 정보의 닉네임 (모르면 null → 홈에서 Firebase 표시 이름을 쓴다) */
	public static void routeSignedIn(Activity activity, FirebaseUser user, @Nullable String nickname) {
		if ((!isEmailUser(user) || user.isEmailVerified()) && SaveLoginActivity.returnIfPending(activity)) return;
        Intent next;
		if (isEmailUser(user) && !user.isEmailVerified()) {
			next = new Intent(activity, EmailVerifyActivity.class);
		} else {
			next = new Intent(activity, HomeActivity.class).putExtra(HomeActivity.EXTRA_NICKNAME, nickname);
		}
		if (!SaveLoginActivity.isPending()) next.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
		activity.startActivity(next);
	}

	/** Firebase 로그아웃과 함께 Google 계정 선택 상태도 지워 다음 로그인 때 계정을 다시 고르게 한다. */
	public static void signOut(Context context) {
		if (!isConfigured(context)) {
			return;
		}
		FirebaseAuth.getInstance().signOut();
		CredentialManager.create(context).clearCredentialStateAsync(
				new ClearCredentialStateRequest(),
				null,
				ContextCompat.getMainExecutor(context),
				new CredentialManagerCallback<Void, ClearCredentialException>() {
					@Override
					public void onResult(Void result) {
					}

					@Override
					public void onError(ClearCredentialException e) {
					}
				});
	}

    static void showDeletingAccountPrompt(Activity activity, FirebaseUser user) {
        if (activity.isFinishing() || activity.isDestroyed()) return;
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.member_deleting)
                .setMessage(R.string.member_deleting_retry)
                .setNegativeButton(android.R.string.cancel, (dialog, which) -> signOut(activity))
                .setOnCancelListener(dialog -> signOut(activity))
                .setPositiveButton(android.R.string.ok, (dialog, which) ->
                        MemberApi.cancelDeletion(user, result -> {
                            FirebaseUser current = currentUser(activity);
                            if (current == null || !user.getUid().equals(current.getUid())) return;
                            if (result.isMember() && result.member != null
                                    && user.getUid().equals(result.member.uid)) {
                                if (!activity.isFinishing() && !activity.isDestroyed()) {
                                    routeSignedIn(activity, current, result.member.nickname);
                                    activity.finish();
                                }
                            } else {
                                signOut(activity);
                                int message = result.outcome == MemberApi.Outcome.REAUTHENTICATION_REQUIRED
                                        ? R.string.member_deletion_reauth : memberMessage(result.outcome);
                                android.widget.Toast.makeText(activity, message, android.widget.Toast.LENGTH_LONG).show();
                            }
                        }))
                .show();
    }

	/** 회원 API 실패를 사용자 안내 문구로 바꾼다. */
	public static int memberMessage(MemberApi.Outcome outcome) {
		switch (outcome) {
			case ACCOUNT_DELETING:
				return R.string.member_deleting;
			case TERMS_OUTDATED:
				return R.string.member_terms_outdated;
			case PROVIDER_UNSUPPORTED:
				return R.string.member_provider_unsupported;
			case NOT_CONFIGURED:
				return R.string.member_server_missing;
			case NETWORK:
				return R.string.network_error;
			default:
				return R.string.member_failed;
		}
	}

	/** 이메일 가입자의 닉네임: 가입 때 Firebase 표시 이름으로 저장한 값(서버 규칙 1~12자), 없으면 기본 닉네임. */
	public static String signUpNickname(Context context, FirebaseUser user) {
		String name = user.getDisplayName() == null ? "" : user.getDisplayName().strip();
		return name.isEmpty() ? context.getString(R.string.default_nickname) : NicknameRules.truncate(name);
	}

	/** 로그아웃 후 시작 화면으로 돌아간다. */
	public static void signOutToStart(Activity activity) {
        if (SaveLoginActivity.isPending()) {
            // Return canceled to the collection owner; never clear its task.
            signOut(activity);
            SaveLoginActivity.clear();
            activity.startActivity(new Intent(activity, SaveLoginActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
            activity.finish();
            return;
        }
        signOut(activity);
        openStartClearingTask(activity);
    }

    static void openStartClearingTask(Activity activity) {
		Intent start = new Intent(activity, StartActivity.class);
		start.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
		activity.startActivity(start);
	}
}
