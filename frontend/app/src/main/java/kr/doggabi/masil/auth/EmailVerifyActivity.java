package kr.doggabi.masil.auth;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;
import androidx.lifecycle.Lifecycle;

import com.google.firebase.FirebaseNetworkException;
import com.google.firebase.FirebaseTooManyRequestsException;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;

import kr.doggabi.masil.R;
import kr.doggabi.masil.databinding.ActivityEmailVerifyBinding;
import kr.doggabi.masil.ui.SystemInsets;
import kr.doggabi.masil.ui.TopToast;

/**
 * 12 메일 인증 대기. 화면이 보이는 동안 3초마다 인증 여부를 확인해 링크를 누르면 자동으로 넘어간다.
 * 인증 전에는 개인 기록 기능을 쓸 수 없으므로(PRD AUTH01) 뒤로 가면 로그아웃하고 시작 화면으로 돌아간다.
 * 다시 보내기 대기 시간은 VerifyMailCooldown이 계정별로 기억한다.
 */
public class EmailVerifyActivity extends AppCompatActivity {

	private static final String STATE_LINK_MODE = "linkMode";
	private static final long POLL_MILLIS = 3000;

	private ActivityEmailVerifyBinding binding;
	private TopToast toast;
	private String uid;
	private boolean linkMode;
	private boolean checkingAvailability;
	private boolean sending;
	private boolean confirming;

	private final Runnable poll = this::checkVerified;
	private final Runnable tick = this::updateSendButton;

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		FirebaseUser user = AuthSession.currentUser(this);
		if (user == null) {
			AuthSession.signOutToStart(this);
			finish();
			return;
		}
		uid = user.getUid();
		SystemInsets.enableDarkEdgeToEdge(this);
		binding = ActivityEmailVerifyBinding.inflate(getLayoutInflater());
		setContentView(binding.getRoot());
		SystemInsets.applyToContent(this, binding.content, binding.toast.getRoot());
		toast = new TopToast(binding.toast);

		linkMode = savedInstanceState == null || savedInstanceState.getBoolean(STATE_LINK_MODE, true);
		showMode(user);
		binding.topBar.back.setOnClickListener(v -> leave());
		getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
			@Override
			public void handleOnBackPressed() {
				leave();
			}
		});
		binding.openMailButton.setOnClickListener(v -> openMailApp());
		binding.sendButton.setOnClickListener(v -> sendVerification());
		binding.confirmCode.setOnClickListener(v -> confirmCode());
		checkingAvailability = true;
		updateSendButton();
		MemberApi.emailCodeAvailability(user, result -> {
			if (isFinishing() || isDestroyed()) return;
			linkMode = !result.isMember();
			checkingAvailability = false;
			showMode(user);
			updateSendButton();
		});
	}

	@Override
	protected void onSaveInstanceState(Bundle state) {
		super.onSaveInstanceState(state);
		state.putBoolean(STATE_LINK_MODE, linkMode);
	}

	private void showMode(FirebaseUser user) {
		binding.verifyBody.setText(getString(linkMode ? R.string.verify_body : R.string.verify_code_body, user.getEmail()));
		binding.verifyNotice.setText(linkMode ? R.string.verify_notice : R.string.verify_code_notice);
		int visibility = linkMode ? View.GONE : View.VISIBLE;
		binding.verificationCode.setVisibility(visibility);
		binding.confirmCode.setVisibility(visibility);
	}

	@Override
	protected void onResume() {
		super.onResume();
		if (binding == null) return;
		updateSendButton();
		binding.getRoot().postDelayed(poll, POLL_MILLIS);
	}

	@Override
	protected void onPause() {
		super.onPause();
		if (binding == null) return;
		binding.getRoot().removeCallbacks(poll);
		binding.getRoot().removeCallbacks(tick);
	}

	private void checkVerified() {
		FirebaseUser user = AuthSession.currentUser(this);
		if (user == null) {
			return;
		}
		user.reload().addOnCompleteListener(this, task -> {
			if (isFinishing()) return;
			FirebaseUser refreshed = AuthSession.currentUser(this);
			if (task.isSuccessful() && refreshed != null && uid.equals(refreshed.getUid())
					&& refreshed.isEmailVerified()) {
				refreshVerifiedSession(refreshed);
			} else {
				scheduleVerificationCheck();
			}
		});
	}

	private void refreshVerifiedSession(FirebaseUser user) {
		// Personal APIs use the verified-email claim in the ID token.
		user.getIdToken(true).addOnCompleteListener(this, task -> {
			if (isFinishing()) return;
			FirebaseUser current = AuthSession.currentUser(this);
			if (task.isSuccessful() && current != null && uid.equals(current.getUid())) {
				AuthSession.routeSignedIn(this, current);
				finish();
			} else {
				scheduleVerificationCheck();
			}
		});
	}

	private void scheduleVerificationCheck() {
		if (!getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.RESUMED)) return;
		binding.getRoot().removeCallbacks(poll);
		binding.getRoot().postDelayed(poll, POLL_MILLIS);
	}

	private void updateSendButton() {
		binding.getRoot().removeCallbacks(tick);
		long remaining = VerifyMailCooldown.remainingMillis(this, uid);
		if (remaining > 0) {
			long seconds = (remaining + 999) / 1000;
			binding.sendButton.setEnabled(false);
			binding.sendButton.setText(getString(R.string.resend_wait, (int) (seconds / 60), (int) (seconds % 60)));
			binding.getRoot().postDelayed(tick, 1000);
		} else {
			binding.sendButton.setEnabled(!checkingAvailability && !sending);
			int label = linkMode ? R.string.verify_link_send : R.string.verify_code_send;
			if (VerifyMailCooldown.hasSent(this, uid)) {
				label = linkMode ? R.string.resend : R.string.verify_code_resend;
			}
			binding.sendButton.setText(sending ? R.string.verify_sending : label);
		}
	}

	private void sendVerification() {
		FirebaseUser user = AuthSession.currentUser(this);
		if (checkingAvailability || sending || user == null || !uid.equals(user.getUid())) return;
		sending = true;
		updateSendButton();
		if (linkMode) {
			sendLink(user);
			return;
		}
		MemberApi.sendEmailCode(user, result -> {
			if (isFinishing() || isDestroyed()) return;
			if (result.outcome == MemberApi.Outcome.OTP_UNAVAILABLE) {
				linkMode = true;
				showMode(user);
				sendLink(user);
			} else if (result.isMember()) {
				finishSend(R.string.verify_code_sent, true);
			} else {
				finishSend(result.outcome == MemberApi.Outcome.OTP_RATE_LIMITED
						? R.string.login_too_many : R.string.resend_failed, false);
			}
		});
	}

	private void sendLink(FirebaseUser user) {
		user.sendEmailVerification().addOnCompleteListener(task -> {
			if (isFinishing() || isDestroyed()) return;
			int message = R.string.resend_failed;
			if (task.isSuccessful()) message = R.string.resend_done;
			else if (task.getException() instanceof FirebaseNetworkException) message = R.string.network_error;
			else if (task.getException() instanceof FirebaseTooManyRequestsException) message = R.string.login_too_many;
			finishSend(message, task.isSuccessful());
		});
	}

	private void finishSend(int message, boolean sent) {
		if (sent) VerifyMailCooldown.markSent(this, uid);
		sending = false;
		toast.show(message);
		binding.getRoot().removeCallbacks(tick);
		updateSendButton();
	}

	private void confirmCode() {
		FirebaseUser user = AuthSession.currentUser(this);
		if (confirming || user == null || !uid.equals(user.getUid())) return;
		String code = binding.verificationCode.getText().toString();
		if (!code.matches("[0-9]{6}")) {
			toast.show(R.string.verify_code_format);
			return;
		}
		confirming = true;
		binding.confirmCode.setEnabled(false);
		MemberApi.confirmEmailCode(user, code, result -> {
			if (isFinishing() || isDestroyed()) return;
			FirebaseUser current = AuthSession.currentUser(this);
			if (current == null || !uid.equals(current.getUid())) return;
			if (result.actionCode == null) {
				finishConfirmation(result.outcome == MemberApi.Outcome.OTP_INVALID
						? R.string.verify_code_invalid : R.string.verify_code_failed);
				return;
			}
			FirebaseAuth.getInstance().applyActionCode(result.actionCode).addOnCompleteListener(task -> {
				if (isFinishing() || isDestroyed()) return;
				if (task.isSuccessful()) {
					binding.verificationCode.getText().clear();
					checkVerified();
				} else {
					finishConfirmation(R.string.verify_code_failed);
				}
			});
		});
	}

	private void finishConfirmation(int message) {
		confirming = false;
		binding.confirmCode.setEnabled(true);
		toast.show(message);
	}

	private void openMailApp() {
		Intent mail = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_EMAIL)
				.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
		try {
			startActivity(mail);
		} catch (ActivityNotFoundException e) {
			toast.show(R.string.no_mail_app);
		}
	}

	private void leave() {
		AuthSession.signOutToStart(this);
		finish();
	}
}
