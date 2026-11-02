package kr.doggabi.masil.ui;

import android.app.Activity;
import android.graphics.Color;
import android.view.View;
import android.view.ViewGroup;

import androidx.activity.ComponentActivity;
import androidx.activity.EdgeToEdge;
import androidx.activity.SystemBarStyle;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

/** 화면 끝까지 그리는(edge-to-edge) 어두운 화면에서 시스템 바·키보드 영역만큼 여백을 준다. */
public final class SystemInsets {

	private SystemInsets() {
	}

	/** 상태 표시줄·내비게이션 바를 투명하게 하고 밝은 아이콘을 쓴다. */
	public static void enableDarkEdgeToEdge(ComponentActivity activity) {
		EdgeToEdge.enable(activity,
				SystemBarStyle.dark(Color.TRANSPARENT),
				SystemBarStyle.dark(Color.TRANSPARENT));
	}

	/** content에 시스템 바(및 키보드) 높이만큼 위·아래 여백, toast에는 상태 표시줄 아래 8dp 여백을 준다. */
	public static void applyToContent(Activity activity, View content, View toast) {
		int toastGap = Math.round(8 * activity.getResources().getDisplayMetrics().density);
		ViewCompat.setOnApplyWindowInsetsListener(content, (v, windowInsets) -> {
			Insets bars = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars());
			Insets ime = windowInsets.getInsets(WindowInsetsCompat.Type.ime());
			v.setPadding(bars.left, bars.top, bars.right, Math.max(bars.bottom, ime.bottom));
			if (toast != null) {
				ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) toast.getLayoutParams();
				lp.topMargin = bars.top + toastGap;
				toast.setLayoutParams(lp);
			}
			return WindowInsetsCompat.CONSUMED;
		});
	}
}
