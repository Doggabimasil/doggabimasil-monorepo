package kr.doggabi.masil.auth;

import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.Editable;
import android.text.TextWatcher;
import android.text.TextUtils;
import android.util.Patterns;
import android.util.Base64;
import android.view.View;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;

import kr.doggabi.masil.R;
import kr.doggabi.masil.databinding.ActivitySignUpBinding;
import kr.doggabi.masil.ui.PasswordToggle;
import kr.doggabi.masil.ui.SystemInsets;
import kr.doggabi.masil.ui.TextFieldState;

/** 10 가입 · 정보 입력: 닉네임 · 이메일 · 비밀번호(규칙 안내 유지). 다음 → 11 약관 동의. */
public class SignUpActivity extends AppCompatActivity {

	private ActivitySignUpBinding binding;
	private TextFieldState emailState;
	private static final Verification verification = new Verification();
	private SharedPreferences pendingCode;
	private final Runnable tick = this::updateCountdown;
	private long nextTransition;
	private long resendLabelSeconds = -1;
	private long codeLabelSeconds = -1;
	private boolean renderedBusy;
	private boolean resumed;
	private boolean sentOnThisScreen;

	private static final class Verification {
		String email, challenge, proof;
		long deadline, resendDeadline, proofDeadline;
		int status;
		boolean busy;
		long requestId;

		void clear() {
			requestId++;
			email = challenge = proof = null;
			deadline = resendDeadline = proofDeadline = 0;
			status = 0;
			busy = false;
		}
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		SystemInsets.enableDarkEdgeToEdge(this);
		binding = ActivitySignUpBinding.inflate(getLayoutInflater());
		pendingCode = getSharedPreferences("pending_signup_code", MODE_PRIVATE);
		setContentView(binding.getRoot());
		SystemInsets.applyToContent(this, binding.content, binding.toast.getRoot());

		binding.topBar.step.setText(R.string.step_1_of_2);
		binding.topBar.back.setOnClickListener(v -> finish());

		new TextFieldState(binding.nicknameInput, binding.nicknameLabel);
		emailState = new TextFieldState(binding.emailInput, binding.emailLabel);
		binding.emailErrorText.setText(R.string.error_email_format);
		new TextFieldState(binding.passwordInput, binding.passwordLabel);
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
				update();
			}
		};
		binding.nicknameInput.addTextChangedListener(watcher);
		if (verification.email != null && (verification.busy
				|| verification.deadline > SystemClock.elapsedRealtime() || verified())) {
			binding.emailInput.setText(verification.email);
		}
		binding.emailInput.addTextChangedListener(watcher);
		binding.signupCode.addTextChangedListener(watcher);
		binding.passwordInput.addTextChangedListener(watcher);
		binding.passwordConfirmation.addTextChangedListener(watcher);
		binding.ruleLength.setText(getString(R.string.rule_length,
				PasswordRules.MIN_LENGTH, PasswordRules.MAX_LENGTH));
		binding.nextButton.setOnClickListener(v -> next());
		binding.sendSignupCode.setOnClickListener(v -> sendCode());
		binding.confirmSignupCode.setOnClickListener(v -> confirmCode());

		// 약관 동의에서 뒤로 돌아온 경우 입력값을 되살린다 (비밀번호는 메모리에만 있음).
		SignUpDraft draft = SignUpDraft.get();
		if (draft != null) {
			binding.nicknameInput.setText(draft.nickname);
			binding.emailInput.setText(draft.email);
		}
		update();
	}

	private void update() {
		String password = binding.passwordInput.getText().toString();
		boolean length = PasswordRules.hasValidLength(password);
		boolean common = length && PasswordRules.isCommon(password);
		boolean tooLong = password.codePointCount(0, password.length()) > PasswordRules.MAX_LENGTH;
		if (binding.ruleLength.isSelected() != length) setRule(binding.ruleLength, length);
		binding.passwordError.setVisibility(common || tooLong ? View.VISIBLE : View.GONE);
		if (common) binding.passwordError.setText(R.string.password_common);
		if (tooLong) binding.passwordError.setText(getString(R.string.password_too_long, PasswordRules.MAX_LENGTH));
		CharSequence confirmation = binding.passwordConfirmation.getText();
		boolean matches = TextUtils.equals(password, confirmation);
		binding.passwordMismatch.setVisibility(confirmation.length() > 0 && !matches ? View.VISIBLE : View.GONE);

		String email = email();
		boolean validEmail = isValidEmail(email);
		boolean invalid = !email.isEmpty() && !validEmail;
		if (emailState.hasError() != invalid) emailState.setError(invalid);
		binding.emailErrorRow.setVisibility(invalid ? View.VISIBLE : View.GONE);
		updateVerification(email, validEmail);
		binding.nextButton.setEnabled(NicknameRules.isValid(nickname())
				&& validEmail && length && !common && matches && verified());
	}

	private boolean verified() {
		return verification.proof != null && verification.proofDeadline > SystemClock.elapsedRealtime();
	}

	private void updateVerification(String email, boolean validEmail) {
		if (verification.email != null && !verification.email.equals(email)) {
			sentOnThisScreen = false;
			verification.clear();
			binding.signupCode.getText().clear();
		}
		if (validEmail && verification.email == null) restorePendingCode(email);
		long now = SystemClock.elapsedRealtime();
		long remaining = Math.max(0, verification.deadline - now);
		long resendRemaining = Math.max(0, verification.resendDeadline - now);
		boolean sent = verification.challenge != null;
		boolean done = verified();
		boolean active = sent && remaining > 0 && !done;
		binding.sendSignupCode.setEnabled(validEmail && !verification.busy && !done && resendRemaining == 0);
		boolean showSendWait = sent && !done && resendRemaining > 0;
		boolean countdownInButton = showSendWait && sentOnThisScreen;
		if (!countdownInButton) {
			binding.sendSignupCode.setText(sentOnThisScreen ? R.string.verify_code_resend : R.string.verify_code_send);
			binding.sendSignupCode.setContentDescription(null);
		}
		binding.signupResendTimer.setVisibility(showSendWait && !sentOnThisScreen ? View.VISIBLE : View.GONE);
		if (!showSendWait) resendLabelSeconds = -1;
		binding.confirmSignupCode.setEnabled(!done && !verification.busy
				&& binding.signupCode.getText().toString().matches("[0-9]{6}"));
		binding.signupCodeTimer.setVisibility(active ? View.VISIBLE : View.GONE);
		if (!active) codeLabelSeconds = -1;
		int status = verification.status;
		if (done) status = R.string.signup_code_verified;
		else if (verification.proof != null) status = R.string.signup_proof_expired;
		else if (sent && !active) status = R.string.signup_code_expired;
		binding.signupCodeStatus.setVisibility(status == 0 ? View.GONE : View.VISIBLE);
		if (status != 0) binding.signupCodeStatus.setText(status);
		renderedBusy = verification.busy;
		nextTransition = Long.MAX_VALUE;
		if (active) nextTransition = verification.deadline;
		if (sent && !done && resendRemaining > 0) {
			nextTransition = Math.min(nextTransition, verification.resendDeadline);
		}
		if (done) nextTransition = verification.proofDeadline;
		renderCountdown(now);
	}

	private void updateCountdown() {
		long now = SystemClock.elapsedRealtime();
		if (now >= nextTransition || renderedBusy != verification.busy) {
			update();
			return;
		}
		renderCountdown(now);
	}

	private void renderCountdown(long now) {
		long codeRemaining = binding.signupCodeTimer.getVisibility() == View.VISIBLE
				? verification.deadline - now : 0;
		long resendRemaining = verification.challenge != null && !verified()
				? verification.resendDeadline - now : 0;
		if (codeRemaining > 0) {
			long seconds = (codeRemaining + 999) / 1000;
			if (seconds != codeLabelSeconds) {
				binding.signupCodeTimer.setText(getString(R.string.signup_code_timer, seconds / 60, seconds % 60));
				codeLabelSeconds = seconds;
			}
		}
		if (resendRemaining > 0) {
			long seconds = (resendRemaining + 999) / 1000;
			if (seconds != resendLabelSeconds) {
				if (sentOnThisScreen) {
					binding.sendSignupCode.setText(getString(R.string.signup_code_timer, seconds / 60, seconds % 60));
					binding.sendSignupCode.setContentDescription(
							getString(R.string.signup_resend_description, seconds / 60, seconds % 60));
				} else {
					binding.signupResendTimer.setText(getString(R.string.signup_resend_timer, seconds / 60, seconds % 60));
				}
				resendLabelSeconds = seconds;
			}
		}
		binding.getRoot().removeCallbacks(tick);
		if (!resumed) return;
		// A verified form only needs a callback at proof expiry. Pending requests are
		// polled in case their callbacks belong to an earlier instance of this screen.
		long delay = nextTransition - now;
		if (codeRemaining > 0 || resendRemaining > 0 || renderedBusy) delay = Math.min(delay, 1000);
		if (nextTransition != Long.MAX_VALUE || renderedBusy) {
			binding.getRoot().postDelayed(tick, Math.max(1, delay));
		}
	}

	private void sendCode() {
		String address = email();
		if (!isValidEmail(address) || !binding.sendSignupCode.isEnabled()) return;
		verification.email = address;
		verification.busy = true;
		long requestId = ++verification.requestId;
		update();
		SignupEmailApi.send(address, (status, payload) -> {
			if (requestId != verification.requestId) return;
			verification.busy = false;
			if (payload != null && !payload.optString("challengeId").isEmpty() && payload.optLong("expiresIn") > 0) {
				verification.challenge = payload.optString("challengeId");
				long validMillis = Math.min(600, payload.optLong("expiresIn")) * 1000;
				long resendMillis = Math.min(180, Math.max(0,
						payload.optLong("resendIn", Math.max(0, validMillis / 1000 - 420)))) * 1000;
				long now = SystemClock.elapsedRealtime();
				long wallTime = System.currentTimeMillis();
				verification.deadline = now + validMillis;
				verification.resendDeadline = now + resendMillis;
				verification.proof = null;
				verification.proofDeadline = 0;
				pendingCode.edit().putString("addressKey", addressKey(address))
						.putString("challenge", verification.challenge)
						.putLong("expiresAt", wallTime + validMillis)
						.putLong("resendAt", wallTime + resendMillis).apply();
				verification.status = R.string.verify_code_sent;
				if (!isFinishing() && !isDestroyed()) {
					sentOnThisScreen = true;
					binding.signupCode.getText().clear();
				}
			} else {
				verification.status = status == 429 ? R.string.signup_code_rate_limit : R.string.resend_failed;
			}
			if (!isFinishing() && !isDestroyed()) update();
		});
	}

	private void confirmCode() {
		if (!binding.confirmSignupCode.isEnabled()) return;
		String challenge = verification.challenge;
		if (challenge == null || verification.deadline <= SystemClock.elapsedRealtime()) {
			verification.status = challenge == null ? R.string.signup_code_send_first : R.string.signup_code_expired;
			update();
			return;
		}
		String code = binding.signupCode.getText().toString();
		verification.busy = true;
		update();
		SignupEmailApi.confirm(challenge, code, (status, payload) -> {
			if (!challenge.equals(verification.challenge)) return;
			verification.busy = false;
			if (payload != null && !payload.optString("proof").isEmpty() && payload.optLong("expiresIn") > 0) {
				if (challenge.equals(pendingCode.getString("challenge", null))) pendingCode.edit().clear().apply();
				verification.proof = payload.optString("proof");
				verification.proofDeadline = SystemClock.elapsedRealtime() + payload.optLong("expiresIn") * 1000;
			} else {
				verification.status = status == 400 ? R.string.verify_code_invalid : R.string.verify_code_failed;
			}
			if (!isFinishing() && !isDestroyed()) update();
		});
	}

	private void restorePendingCode(String email) {
		String challenge = pendingCode.getString("challenge", null);
		if (challenge == null) return;
		long remaining = pendingCode.getLong("expiresAt", 0) - System.currentTimeMillis();
		if (remaining <= 0 || remaining > 600_000L) {
			pendingCode.edit().clear().apply();
		} else if (addressKey(email).equals(pendingCode.getString("addressKey", null))) {
			verification.email = email;
			verification.challenge = challenge;
			long now = SystemClock.elapsedRealtime();
			verification.deadline = now + remaining;
			long resendAt = pendingCode.getLong("resendAt", pendingCode.getLong("expiresAt", 0) - 420_000L);
			verification.resendDeadline = now + Math.min(180_000L, Math.max(0, resendAt - System.currentTimeMillis()));
		}
	}

	private static String addressKey(String email) {
		try {
			byte[] digest = MessageDigest.getInstance("SHA-256")
					.digest(email.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8));
			return Base64.encodeToString(digest, Base64.NO_WRAP);
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

	@Override
	protected void onResume() {
		super.onResume();
		resumed = true;
		update();
	}

	@Override
	protected void onPause() {
		resumed = false;
		binding.getRoot().removeCallbacks(tick);
		super.onPause();
	}

	private void setRule(TextView chip, boolean met) {
		chip.setBackgroundResource(met ? R.drawable.bg_rule_chip_on : R.drawable.bg_rule_chip_off);
		chip.setCompoundDrawablesRelativeWithIntrinsicBounds(
				met ? R.drawable.ic_rule_check : R.drawable.ic_rule_dot, 0, 0, 0);
		chip.setTextColor(ContextCompat.getColor(this, met ? R.color.accent_dokkaebi : R.color.text_muted));
		chip.setSelected(met);
	}

	private void next() {
		String email = email();
		if (!isValidEmail(email) || !verified() || !email.equals(verification.email)) {
			update();
			return;
		}
		String password = binding.passwordInput.getText().toString();
		if (!PasswordRules.isValid(password) || !TextUtils.equals(password, binding.passwordConfirmation.getText())) return;
		SignUpDraft.set(nickname(), email, password, verification.challenge, verification.proof, verification.proofDeadline);
		startActivity(new Intent(this, SignUpConsentActivity.class));
	}

	@Override
	protected void onDestroy() {
		super.onDestroy();
		// 가입을 그만두고 나가면 메모리의 비밀번호도 지운다.
		if (isFinishing()) {
			SignUpDraft.clear();
		}
	}

	private String email() {
		return binding.emailInput.getText().toString().trim();
	}

	private static boolean isValidEmail(String email) {
		if (!Patterns.EMAIL_ADDRESS.matcher(email).matches()) return false;
		String local = email.substring(0, email.indexOf('@'));
		return !local.startsWith(".") && !local.endsWith(".") && !local.contains("..");
	}

	private String nickname() {
		return binding.nicknameInput.getText().toString().trim();
	}
}
