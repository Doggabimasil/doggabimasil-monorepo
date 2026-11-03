package kr.doggabi.masil.ui;

import android.widget.EditText;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import kr.doggabi.masil.R;

/**
 * Login/TextField 상태: 기본(레이블 soft) · 포커스(청록 2dp + 레이블 청록) · 오류(빨강 테두리 + 레이블 빨강).
 * 테두리 두께는 field_background 선택자가, 레이블 색은 이 클래스가 맞춘다.
 */
public final class TextFieldState {

	private final EditText field;
	private final TextView label;
	private boolean error;

	public TextFieldState(EditText field, TextView label) {
		this.field = field;
		this.label = label;
		field.setOnFocusChangeListener((v, hasFocus) -> refresh());
		refresh();
	}

	public void setError(boolean error) {
		this.error = error;
		refresh();
	}

	public boolean hasError() {
		return error;
	}

	private void refresh() {
		int labelColor;
		if (error) {
			field.setBackgroundResource(R.drawable.field_background_error);
			labelColor = R.color.state_error;
		} else {
			field.setBackgroundResource(R.drawable.field_background);
			labelColor = field.hasFocus() ? R.color.accent_dokkaebi : R.color.text_soft;
		}
		label.setTextColor(ContextCompat.getColor(label.getContext(), labelColor));
	}
}
