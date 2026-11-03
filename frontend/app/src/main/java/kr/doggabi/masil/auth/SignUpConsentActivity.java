package kr.doggabi.masil.auth;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;

import com.google.firebase.FirebaseNetworkException;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseAuthUserCollisionException;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.auth.UserProfileChangeRequest;

import kr.doggabi.masil.R;
import kr.doggabi.masil.databinding.ActivitySignUpConsentBinding;
import kr.doggabi.masil.ui.LoadingButton;
import kr.doggabi.masil.ui.SystemInsets;
import kr.doggabi.masil.ui.TopToast;

/** 11 가입 · 약관 동의 (05와 같은 항목·순서). 동의하고 가입하기 → 계정 생성 · 인증 메일 발송 → 12 메일 인증 대기. */
public class SignUpConsentActivity extends AppCompatActivity {

	private static final String STATE_CONSENTS = "consents";

	private ActivitySignUpConsentBinding binding;
	private ConsentGroup consentGroup;
	private TopToast toast;
	private boolean loading;

	/** 가입 처리 중에는 뒤로 가기로 화면을 떠나지 못하게 한다. */
	private final OnBackPressedCallback blockBackWhileLoading = new OnBackPressedCallback(false) {
		@Override
		public void handleOnBackPressed() {
		}
	};

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		if (SignUpDraft.get() == null) {
			// 앱이 다시 시작되어 1단계 입력이 사라진 경우
			finish();
			return;
		}
		SystemInsets.enableDarkEdgeToEdge(this);
		binding = ActivitySignUpConsentBinding.inflate(getLayoutInflater());
		setContentView(binding.getRoot());
		SystemInsets.applyToContent(this, binding.content, binding.toast.getRoot());
		toast = new TopToast(binding.toast);
		getOnBackPressedDispatcher().addCallback(this, blockBackWhileLoading);

		binding.topBar.step.setText(R.string.step_2_of_2);
		binding.topBar.back.setOnClickListener(v -> finish());
		consentGroup = new ConsentGroup(binding.consentList, this::updateButton);
		consentGroup.restoreState(savedInstanceState, STATE_CONSENTS);
		binding.submitButton.setOnClickListener(v -> submit());
		updateButton();
	}

	@Override
	protected void onSaveInstanceState(Bundle outState) {
		super.onSaveInstanceState(outState);
		if (consentGroup != null) {
			consentGroup.saveState(outState, STATE_CONSENTS);
		}
	}

	private void updateButton() {
		if (binding != null && consentGroup != null) {
			binding.submitButton.setEnabled(consentGroup.requiredAccepted());
		}
	}

	private void submit() {
		SignUpDraft draft = SignUpDraft.get();
		if (loading || draft == null) {
			return;
		}
		if (!AuthSession.isConfigured(this)) {
			toast.show(R.string.firebase_missing);
			return;
		}
		Consents consents = consentGroup.result();
		// 화면 회전 등으로 이 화면이 사라져도 가입 마무리(동의 저장·인증 메일·이동)는 끝까지 실행되도록
		// 결과 처리를 화면이 아닌 앱 컨텍스트에 묶는다.
		Context app = getApplicationContext();
		setLoading(true);
		FirebaseAuth.getInstance().createUserWithEmailAndPassword(draft.email, draft.password)
				.addOnCompleteListener(task -> {
					if (!task.isSuccessful()) {
						showFailure(task.getException());
						return;
					}
					FirebaseUser user = task.getResult().getUser();
					if (user == null) {
						showFailure(null);
						return;
					}
					MemberStore.save(app, user.getUid(), draft.nickname, AuthSession.PROVIDER_EMAIL, consents);
					// 닉네임 저장과 인증 메일 발송은 실패해도 가입 자체는 끝났으므로 다음 화면으로 간다.
					// 인증 메일은 12 화면에서 다시 보낼 수 있다.
					user.updateProfile(new UserProfileChangeRequest.Builder().setDisplayName(draft.nickname).build());
					user.sendEmailVerification().addOnCompleteListener(sent -> {
						if (sent.isSuccessful()) {
							VerifyMailCooldown.markSent(app, user.getUid());
						}
						SignUpDraft.clear();
						app.startActivity(new Intent(app, EmailVerifyActivity.class)
								.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
					});
				});
	}

	private void showFailure(Exception e) {
		if (isDestroyed()) {
			return;
		}
		setLoading(false);
		if (e instanceof FirebaseAuthUserCollisionException) {
			toast.show(R.string.sign_up_email_in_use);
		} else if (e instanceof FirebaseNetworkException) {
			toast.show(R.string.network_error);
		} else {
			toast.show(R.string.sign_up_failed);
		}
	}

	private void setLoading(boolean loading) {
		this.loading = loading;
		LoadingButton.setLoading(binding.submitButton, loading, getString(R.string.consent_email_submit));
		binding.topBar.back.setEnabled(!loading);
		blockBackWhileLoading.setEnabled(loading);
	}
}
