package kr.doggabi.masil.auth;

import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Patterns;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.google.firebase.FirebaseNetworkException;
import com.google.firebase.FirebaseTooManyRequestsException;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException;
import com.google.firebase.auth.FirebaseAuthInvalidUserException;
import com.google.firebase.auth.FirebaseUser;

import kr.doggabi.masil.R;
import kr.doggabi.masil.databinding.ActivityEmailLoginBinding;
import kr.doggabi.masil.ui.LoadingButton;
import kr.doggabi.masil.ui.PasswordToggle;
import kr.doggabi.masil.ui.SystemInsets;
import kr.doggabi.masil.ui.TextFieldState;
import kr.doggabi.masil.ui.TopToast;

/**
 * 06~09 이메일 로그인. 입력 전에는 버튼 비활성, 요청 중에는 로딩·입력 잠금.
 * 입력 오류(형식)와 인증 오류(계정 존재를 드러내지 않는 공통 문구)를 구분하고, 어떤 오류 뒤에도 입력값은 지우지 않는다.
 */
public class EmailLoginActivity extends AppCompatActivity {

	private ActivityEmailLoginBinding binding;
	private TextFieldState emailState;
	private TextFieldState passwordState;
	private TopToast toast;
	private boolean loading;

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		SystemInsets.enableDarkEdgeToEdge(this);
		binding = ActivityEmailLoginBinding.inflate(getLayoutInflater());
		setContentView(binding.getRoot());
		SystemInsets.applyToContent(this, binding.content, binding.toast.getRoot());
		toast = new TopToast(binding.toast);

		emailState = new TextFieldState(binding.emailInput, binding.emailLabel);
		passwordState = new TextFieldState(binding.passwordInput, binding.passwordLabel);
		PasswordToggle.bind(binding.passwordInput, binding.passwordToggle);

		TextWatcher watcher = new TextWatcher() {
			@Override
			public void beforeTextChanged(CharSequence s, int start, int count, int after) {
			}

			@Override
			public void onTextChanged(CharSequence s, int start, int before, int count) {
			}

			@Override
			public void afterTextChanged(Editable s) {
				clearError();
				updateButton();
			}
		};
		binding.emailInput.addTextChangedListener(watcher);
		binding.passwordInput.addTextChangedListener(watcher);
		binding.passwordInput.setOnEditorActionListener((v, actionId, event) -> {
			if (actionId == EditorInfo.IME_ACTION_DONE && binding.loginButton.isEnabled()) {
				submit();
				return true;
			}
			return false;
		});

		binding.topBar.back.setOnClickListener(v -> finish());
		binding.backToSimple.setOnClickListener(v -> finish());
		binding.loginButton.setOnClickListener(v -> submit());
		binding.findPasswordLink.setOnClickListener(v -> requestPasswordReset());
		binding.signUpLink.setOnClickListener(v -> startActivity(new Intent(this, SignUpActivity.class)));
		updateButton();
	}

	private void updateButton() {
		binding.loginButton.setEnabled(!loading && binding.emailInput.length() > 0
				&& binding.passwordInput.length() > 0);
	}

	private void submit() {
		if (loading) {
			return;
		}
		hideKeyboard();
		String email = binding.emailInput.getText().toString().trim();
		String password = binding.passwordInput.getText().toString();
		if (!Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
			emailState.setError(true);
			showErrorText(R.string.error_email_format);
			return;
		}
		if (!AuthSession.isConfigured(this)) {
			toast.show(R.string.firebase_missing);
			return;
		}

		setLoading(true);
		FirebaseAuth.getInstance().signInWithEmailAndPassword(email, password)
				.addOnCompleteListener(this, task -> {
					FirebaseUser user = task.isSuccessful() ? task.getResult().getUser() : null;
					if (user != null) {
						// 로딩을 유지한 채 서버 회원 여부를 확인한다.
						MemberApi.me(user, result -> {
							if (!isDestroyed()) {
								onSignedInMember(user, result);
							}
						});
						return;
					}
					setLoading(false);
					Exception e = task.getException();
					if (e instanceof FirebaseAuthInvalidCredentialsException || e instanceof FirebaseAuthInvalidUserException) {
						showCredentialError();
					} else if (e instanceof FirebaseNetworkException) {
						toast.show(R.string.network_error);
					} else if (e instanceof FirebaseTooManyRequestsException) {
						toast.show(R.string.login_too_many);
					} else {
						toast.show(R.string.login_failed);
					}
				});
	}

	private void requestPasswordReset() {
		if (loading) return;
		hideKeyboard();
		clearError();
		String email = binding.emailInput.getText().toString().trim();
		if (!Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
			emailState.setError(true);
			showErrorText(email.isEmpty() ? R.string.error_email_required : R.string.error_email_format);
			binding.emailInput.requestFocus();
			return;
		}
		if (!AuthSession.isConfigured(this)) {
			toast.show(R.string.firebase_missing);
			return;
		}

		setLoading(true);
		FirebaseAuth.getInstance().sendPasswordResetEmail(email).addOnCompleteListener(task -> {
			if (isFinishing() || isDestroyed()) return;
			setLoading(false);
			if (task.isSuccessful() || task.getException() instanceof FirebaseAuthInvalidUserException
					|| task.getException() instanceof FirebaseAuthInvalidCredentialsException) {
				// 등록 여부가 드러나지 않도록 주소가 미등록이어도 같은 안내를 표시한다.
				toast.show(R.string.find_password_sent);
			} else if (task.getException() instanceof FirebaseNetworkException) {
				toast.show(R.string.network_error);
			} else if (task.getException() instanceof FirebaseTooManyRequestsException) {
				toast.show(R.string.login_too_many);
			} else {
				toast.show(R.string.find_password_failed);
			}
		});
	}

	/**
	 * 회원이면 다음 화면(메일 미인증이면 인증 대기), 가입 도중 서버 등록이 끊겼으면 시작 화면의 동의 시트로 보낸다.
	 * 그 밖의 실패는 로그인을 되돌리고 입력값은 그대로 둔다.
	 */
	private void onSignedInMember(FirebaseUser user, MemberApi.Result result) {
		if (result.isMember()) {
			AuthSession.routeSignedIn(this, user, result.member == null ? null : result.member.nickname);
			finish();
		} else if (result.outcome == MemberApi.Outcome.ACCOUNT_DELETING) {
			setLoading(false);
			AuthSession.showDeletingAccountPrompt(this, user);
		} else if (result.outcome == MemberApi.Outcome.REGISTRATION_REQUIRED) {
			startActivity(new Intent(this, StartActivity.class)
					.addFlags(SaveLoginActivity.isPending() ? 0 : Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
			finish();
		} else {
			AuthSession.signOut(this);
			setLoading(false);
			toast.show(AuthSession.memberMessage(result.outcome));
		}
	}

	/** 09 오류: 두 입력창을 오류 상태로, 버튼은 "다시 로그인", 비밀번호 찾기 링크를 강조한다. */
	private void showCredentialError() {
		emailState.setError(true);
		passwordState.setError(true);
		showErrorText(R.string.login_error_credentials);
		binding.loginButton.setText(R.string.login_retry);
		binding.findPasswordLink.setText(R.string.forgot_password);
		binding.findPasswordLink.setTextColor(ContextCompat.getColor(this, R.color.accent_dokkaebi));
	}

	private void showErrorText(int messageRes) {
		binding.errorText.setText(messageRes);
		binding.errorRow.setVisibility(View.VISIBLE);
	}

	private void clearError() {
		if (!emailState.hasError() && !passwordState.hasError()) {
			return;
		}
		emailState.setError(false);
		passwordState.setError(false);
		binding.errorRow.setVisibility(View.GONE);
		binding.loginButton.setText(R.string.login);
		binding.findPasswordLink.setText(R.string.find_password);
		binding.findPasswordLink.setTextColor(ContextCompat.getColor(this, R.color.text_soft));
	}

	/** 08 처리 중: 버튼 로딩, 입력 잠금. */
	private void setLoading(boolean loading) {
		this.loading = loading;
		LoadingButton.setLoading(binding.loginButton, loading, getString(
				emailState.hasError() ? R.string.login_retry : R.string.login));
		float alpha = loading ? 0.5f : 1f;
		for (View v : new View[] {binding.emailInput, binding.passwordInput, binding.passwordToggle,
				binding.emailLabel, binding.passwordLabel}) {
			v.setEnabled(!loading);
			v.setAlpha(alpha);
		}
		binding.findPasswordLink.setEnabled(!loading);
		binding.findPasswordLink.setAlpha(alpha);
		binding.signUpLink.setEnabled(!loading);
		if (!loading) updateButton();
	}

	private void hideKeyboard() {
		View focus = getCurrentFocus();
		if (focus != null) {
			getSystemService(InputMethodManager.class).hideSoftInputFromWindow(focus.getWindowToken(), 0);
			focus.clearFocus();
		}
	}
}
