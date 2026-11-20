package kr.doggabi.masil.ui;

import android.view.View;

import androidx.core.widget.NestedScrollView;

/** Fades in a fixed app bar as the scrolling cover photo passes behind it. */
public final class PhotoAppBar {
    private PhotoAppBar() { }

    public static void bind(NestedScrollView content, View photo, View surface, View... labels) {
        Runnable update = () -> {
            int height = surface.getHeight();
            if (height == 0) return;
            int photoBottom = photo.getMeasuredHeight() - content.getScrollY();
            float opacity = Math.max(0f, Math.min(1f, 2f - (float) photoBottom / height));
            surface.setAlpha(opacity);
            for (View label : labels) label.setAlpha(opacity);
        };
        content.setOnScrollChangeListener((NestedScrollView v, int x, int y, int oldX, int oldY) -> update.run());
        surface.addOnLayoutChangeListener((v, l, t, r, b, oldL, oldT, oldR, oldB) -> update.run());
    }
}
