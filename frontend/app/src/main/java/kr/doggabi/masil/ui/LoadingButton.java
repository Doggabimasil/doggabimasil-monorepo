package kr.doggabi.masil.ui;

import android.content.Context;

import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.progressindicator.CircularProgressIndicatorSpec;
import com.google.android.material.progressindicator.IndeterminateDrawable;

import kr.doggabi.masil.R;

/** Login/Button · Primary Loading: 색은 그대로 두고 스피너 + "확인하는 중…"으로 바꾼 뒤 누름을 막는다. */
public final class LoadingButton {

	private LoadingButton() {
	}

	public static void setLoading(MaterialButton button, boolean loading, CharSequence idleText) {
		Context context = button.getContext();
		if (loading) {
			float density = context.getResources().getDisplayMetrics().density;
			int color = ContextCompat.getColor(context, R.color.bg_base);
			CircularProgressIndicatorSpec spec = new CircularProgressIndicatorSpec(context, null);
			spec.indicatorSize = Math.round(20 * density);
			spec.trackThickness = Math.round(2.5f * density);
			spec.indicatorInset = 0;
			spec.indicatorColors = new int[] {color};
			spec.trackColor = ColorUtils.setAlphaComponent(color, Math.round(255 * 0.22f));
			button.setIconTint(null);
			button.setIconSize(spec.indicatorSize);
			button.setIcon(IndeterminateDrawable.createCircularDrawable(context, spec));
			button.setText(R.string.checking);
			button.setClickable(false);
		} else {
			button.setIcon(null);
			button.setText(idleText);
			button.setClickable(true);
		}
	}
}
