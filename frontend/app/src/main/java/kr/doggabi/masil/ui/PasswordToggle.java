package kr.doggabi.masil.ui;

import android.content.res.ColorStateList;
import android.text.method.HideReturnsTransformationMethod;
import android.text.method.PasswordTransformationMethod;
import android.widget.EditText;
import android.widget.ImageButton;

import androidx.core.content.ContextCompat;

import kr.doggabi.masil.R;

/** 눈 아이콘으로 비밀번호 표시/숨김. 표시 중에는 아이콘을 청록으로 바꾼다. */
public final class PasswordToggle {

	private PasswordToggle() {
	}

	public static void bind(EditText field, ImageButton toggle) {
		toggle.setOnClickListener(v -> {
			boolean show = field.getTransformationMethod() instanceof PasswordTransformationMethod;
			field.setTransformationMethod(show
					? HideReturnsTransformationMethod.getInstance()
					: PasswordTransformationMethod.getInstance());
			field.setSelection(field.length());
			toggle.setImageTintList(ColorStateList.valueOf(ContextCompat.getColor(toggle.getContext(),
					show ? R.color.accent_dokkaebi : R.color.text_soft)));
		});
	}
}
