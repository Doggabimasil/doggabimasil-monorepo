package kr.doggabi.masil.auth;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;

import com.google.firebase.FirebaseNetworkException;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.FirebaseTooManyRequestsException;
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
		if (draft.proofDeadline <= SystemClock.elapsedRealtime()) {
			toast.show(R.string.signup_proof_expired);
			return;
		}
		Consents consents = consentGroup.result();
		// 화면 회전 등으로 이 화면이 사라져도 가입 마무리(동의 저장·인증 메일·이동)는 끝까지 실행되도록
		// 결과 처리를 화면이 아닌 앱 컨텍스트에 묶는다.
		Context app = getApplicationContext();
		setLoading(true);

		// 앞선 시도에서 계정은 만들었지만 서버 등록이 실패했다면, 계정을 다시 만들지 않고 등록만 다시 한다.
		FirebaseUser existing = AuthSession.currentUser(this);
		if (existing != null && existing.getUid().equals(draft.createdUid)) {
			claimVerifiedEmail(app, existing, draft, consents);
			return;
		}
		if (draft.password == null || !PasswordRules.isValid(draft.password)) {
			finish();
			return;
		}
		FirebaseAuth.getInstance().createUserWithEmailAndPassword(draft.email, draft.password)
				.addOnCompleteListener(task -> {
					FirebaseUser user = task.isSuccessful() ? task.getResult().getUser() : null;
					if (user == null) {
						showFailure(task.getException());
						return;
					}
					draft.createdUid = user.getUid();
					draft.forgetPassword();
					// 닉네임은 Firebase 표시 이름에도 남겨, 서버 등록이 끊겼을 때 동의 시트에서 다시 쓴다.
					user.updateProfile(new UserProfileChangeRequest.Builder().setDisplayName(draft.nickname).build());
					claimVerifiedEmail(app, user, draft, consents);
				});
	}

	private void claimVerifiedEmail(Context app, FirebaseUser user, SignUpDraft draft, Consents consents) {
		MemberApi.claimSignupEmail(user, draft.challenge, draft.proof, result -> {
			if (!result.isMember()) {
				showFailure(null);
				return;
			}
			if (result.actionCode == null) {
				refreshVerifiedUser(app, user, draft, consents);
				return;
			}
			FirebaseAuth.getInstance().applyActionCode(result.actionCode).addOnCompleteListener(applied -> {
				if (applied.isSuccessful()) refreshVerifiedUser(app, user, draft, consents);
				else showFailure(applied.getException());
			});
		});
	}

	private void refreshVerifiedUser(Context app, FirebaseUser user, SignUpDraft draft, Consents consents) {
		user.reload().addOnCompleteListener(reloaded -> {
			if (!reloaded.isSuccessful() || !user.isEmailVerified()) {
				showFailure(reloaded.getException());
				return;
			}
			user.getIdToken(true).addOnCompleteListener(token -> {
				if (token.isSuccessful()) registerMember(app, user, draft, consents);
				else showFailure(token.getException());
			});
		});
	}

	/** 서버 회원 등록(동의 저장) → 인증 메일 발송 → 12 메일 인증 대기. */
	private void registerMember(Context app, FirebaseUser user, SignUpDraft draft, Consents consents) {
		MemberApi.register(user, draft.nickname, consents, result -> {
			if (!result.isMember()) {
				showRegisterFailure(result.outcome);
				return;
			}
			SignUpDraft.clear();
			AuthSession.routeSignedIn(this, user, result.member.nickname);
			finish();
		});
	}

	/** 서버 등록 실패: 계정은 남겨 두고 이 화면에서 다시 시도하게 한다. */
	private void showRegisterFailure(MemberApi.Outcome outcome) {
		if (isDestroyed()) {
			return;
		}
		setLoading(false);
		toast.show(AuthSession.memberMessage(outcome));
	}

	private void showFailure(Exception e) {
		if (isDestroyed()) {
			return;
		}
		setLoading(false);
		if (e instanceof FirebaseTooManyRequestsException) {
			toast.show(R.string.login_too_many);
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
