package kr.doggabi.masil.ui;

import android.view.View;

import kr.doggabi.masil.databinding.LayoutToastBinding;

/** Login/Toast: 화면 상단에 잠깐 보이고 4초 뒤 사라지는 안내. */
public final class TopToast {

	private static final long SHOW_MILLIS = 4000;

	private final LayoutToastBinding binding;
	private final Runnable hide = this::hide;

	public TopToast(LayoutToastBinding binding) {
		this.binding = binding;
	}

	public void show(CharSequence message) {
		View root = binding.getRoot();
		root.removeCallbacks(hide);
		binding.toastText.setText(message);
		if (root.getVisibility() != View.VISIBLE) {
			root.setAlpha(0f);
			root.setVisibility(View.VISIBLE);
			root.animate().alpha(1f).setDuration(150).start();
		}
		root.postDelayed(hide, SHOW_MILLIS);
	}

	public void show(int messageRes) {
		show(binding.getRoot().getContext().getText(messageRes));
	}

	private void hide() {
		View root = binding.getRoot();
		root.animate().alpha(0f).setDuration(150)
				.withEndAction(() -> root.setVisibility(View.GONE))
				.start();
	}
}
