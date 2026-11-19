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
		updateIcon(toggle, !(field.getTransformationMethod() instanceof PasswordTransformationMethod));
		toggle.setOnClickListener(v -> {
			boolean show = field.getTransformationMethod() instanceof PasswordTransformationMethod;
			field.setTransformationMethod(show
					? HideReturnsTransformationMethod.getInstance()
					: PasswordTransformationMethod.getInstance());
			field.setSelection(field.length());
			updateIcon(toggle, show);
		});
	}

	private static void updateIcon(ImageButton toggle, boolean visible) {
		toggle.setImageResource(visible ? R.drawable.ic_eye : R.drawable.ic_eye_off);
		toggle.setImageTintList(ColorStateList.valueOf(ContextCompat.getColor(toggle.getContext(),
				visible ? R.color.accent_dokkaebi : R.color.text_muted)));
		toggle.setContentDescription(toggle.getContext().getString(
				visible ? R.string.hide_password : R.string.show_password));
	}
}
