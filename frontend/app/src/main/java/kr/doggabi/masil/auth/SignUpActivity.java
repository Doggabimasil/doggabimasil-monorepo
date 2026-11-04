package kr.doggabi.masil.auth;

import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Patterns;
import android.view.View;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import kr.doggabi.masil.R;
import kr.doggabi.masil.databinding.ActivitySignUpBinding;
import kr.doggabi.masil.ui.PasswordToggle;
import kr.doggabi.masil.ui.SystemInsets;
import kr.doggabi.masil.ui.TextFieldState;

/** 10 가입 · 정보 입력: 닉네임 · 이메일 · 비밀번호(규칙 안내 유지). 다음 → 11 약관 동의. */
public class SignUpActivity extends AppCompatActivity {

	private ActivitySignUpBinding binding;
	private TextFieldState emailState;

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		SystemInsets.enableDarkEdgeToEdge(this);
		binding = ActivitySignUpBinding.inflate(getLayoutInflater());
		setContentView(binding.getRoot());
		SystemInsets.applyToContent(this, binding.content, binding.toast.getRoot());

		binding.topBar.step.setText(R.string.step_1_of_2);
		binding.topBar.back.setOnClickListener(v -> finish());

		new TextFieldState(binding.nicknameInput, binding.nicknameLabel);
		emailState = new TextFieldState(binding.emailInput, binding.emailLabel);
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
		binding.emailInput.addTextChangedListener(watcher);
		binding.passwordInput.addTextChangedListener(watcher);
		binding.nextButton.setOnClickListener(v -> next());

		// 약관 동의에서 뒤로 돌아온 경우 입력값을 되살린다 (비밀번호는 메모리에만 있음).
		SignUpDraft draft = SignUpDraft.get();
		if (draft != null) {
			binding.nicknameInput.setText(draft.nickname);
			binding.emailInput.setText(draft.email);
			binding.passwordInput.setText(draft.password);
		}
		update();
	}

	private void update() {
		String password = binding.passwordInput.getText().toString();
		boolean length = PasswordRules.hasMinLength(password);
		boolean letterDigit = PasswordRules.hasLetterAndDigit(password);
		boolean symbol = PasswordRules.hasSymbol(password);
		setRule(binding.ruleLength, length);
		setRule(binding.ruleLetterDigit, letterDigit);
		setRule(binding.ruleSymbol, symbol);

		if (emailState.hasError()) {
			emailState.setError(false);
			binding.emailErrorRow.setVisibility(View.GONE);
		}
		binding.nextButton.setEnabled(NicknameRules.isValid(nickname())
				&& binding.emailInput.getText().toString().trim().length() > 0
				&& length && letterDigit && symbol);
	}

	private void setRule(TextView chip, boolean met) {
		chip.setBackgroundResource(met ? R.drawable.bg_rule_chip_on : R.drawable.bg_rule_chip_off);
		chip.setCompoundDrawablesRelativeWithIntrinsicBounds(
				met ? R.drawable.ic_rule_check : R.drawable.ic_rule_dot, 0, 0, 0);
		chip.setTextColor(ContextCompat.getColor(this, met ? R.color.accent_dokkaebi : R.color.text_muted));
		chip.setSelected(met);
	}

	private void next() {
		String email = binding.emailInput.getText().toString().trim();
		if (!Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
			emailState.setError(true);
			binding.emailErrorText.setText(R.string.error_email_format);
			binding.emailErrorRow.setVisibility(View.VISIBLE);
			return;
		}
		SignUpDraft.set(nickname(), email, binding.passwordInput.getText().toString());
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

	private String nickname() {
		return binding.nicknameInput.getText().toString().trim();
	}
}
