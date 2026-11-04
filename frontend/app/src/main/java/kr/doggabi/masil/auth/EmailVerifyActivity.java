package kr.doggabi.masil.auth;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.os.Bundle;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;

import com.google.firebase.FirebaseNetworkException;
import com.google.firebase.FirebaseTooManyRequestsException;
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

	private static final long POLL_MILLIS = 3000;

	private ActivityEmailVerifyBinding binding;
	private TopToast toast;
	private String uid;

	private final Runnable poll = this::checkVerified;
	private final Runnable tick = this::updateResend;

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

		binding.verifyBody.setText(getString(R.string.verify_body, user.getEmail()));
		binding.topBar.back.setOnClickListener(v -> leave());
		getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
			@Override
			public void handleOnBackPressed() {
				leave();
			}
		});
		binding.openMailButton.setOnClickListener(v -> openMailApp());
		binding.resendButton.setOnClickListener(v -> resend());
	}

	@Override
	protected void onResume() {
		super.onResume();
		updateResend();
		binding.getRoot().postDelayed(poll, POLL_MILLIS);
	}

	@Override
	protected void onPause() {
		super.onPause();
		binding.getRoot().removeCallbacks(poll);
		binding.getRoot().removeCallbacks(tick);
	}

	private void checkVerified() {
		FirebaseUser user = AuthSession.currentUser(this);
		if (user == null) {
			return;
		}
		user.reload().addOnCompleteListener(this, task -> {
			FirebaseUser refreshed = AuthSession.currentUser(this);
			if (refreshed != null && refreshed.isEmailVerified()) {
				AuthSession.routeSignedIn(this, refreshed);
				finish();
			} else if (!isFinishing()) {
				binding.getRoot().removeCallbacks(poll);
				binding.getRoot().postDelayed(poll, POLL_MILLIS);
			}
		});
	}

	private void updateResend() {
		long remaining = VerifyMailCooldown.remainingMillis(this, uid);
		if (remaining > 0) {
			long seconds = (remaining + 999) / 1000;
			binding.resendButton.setEnabled(false);
			binding.resendButton.setText(getString(R.string.resend_wait, (int) (seconds / 60), (int) (seconds % 60)));
			binding.getRoot().postDelayed(tick, 1000);
		} else {
			binding.resendButton.setEnabled(true);
			binding.resendButton.setText(R.string.resend);
		}
	}

	private void resend() {
		FirebaseUser user = AuthSession.currentUser(this);
		if (user == null) {
			return;
		}
		binding.resendButton.setEnabled(false);
		user.sendEmailVerification().addOnCompleteListener(this, task -> {
			if (task.isSuccessful()) {
				VerifyMailCooldown.markSent(this, uid);
				toast.show(R.string.resend_done);
			} else if (task.getException() instanceof FirebaseNetworkException) {
				toast.show(R.string.network_error);
			} else if (task.getException() instanceof FirebaseTooManyRequestsException) {
				// Firebase 자체 발송 제한
				toast.show(R.string.login_too_many);
			} else {
				toast.show(R.string.resend_failed);
			}
			binding.getRoot().removeCallbacks(tick);
			updateResend();
		});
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
