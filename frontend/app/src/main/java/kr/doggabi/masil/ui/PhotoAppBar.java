package kr.doggabi.masil.ui;

import android.view.View;
import android.view.animation.DecelerateInterpolator;

import androidx.annotation.Nullable;
import androidx.core.widget.NestedScrollView;

/** Fades in a fixed app bar as the scrolling cover photo passes behind it. */
public final class PhotoAppBar {
    private PhotoAppBar() { }

    public static void bind(NestedScrollView content, View photo, View surface) {
        bind(content, photo, surface, null);
    }

    public static void bindQuickReturn(NestedScrollView content, View photo, View surface, View bar, View title) {
        bind(content, photo, surface, bar, title);
    }

    private static void bind(NestedScrollView content, View photo, View surface,
                             @Nullable View quickReturnBar, View... labels) {
        Runnable update = () -> {
            int height = surface.getHeight();
            if (height == 0) return;
            int photoBottom = photo.getMeasuredHeight() - content.getScrollY();
            float opacity = Math.max(0f, Math.min(1f, 2f - (float) photoBottom / height));
            surface.setAlpha(opacity);
            for (View label : labels) label.setAlpha(opacity);
        };
        content.setOnScrollChangeListener(new NestedScrollView.OnScrollChangeListener() {
            private boolean hidden;

            @Override
            public void onScrollChange(NestedScrollView view, int x, int y, int oldX, int oldY) {
                update.run();
                if (quickReturnBar == null || y == oldY) return;
                boolean shouldHide = y > 0 && y > oldY;
                if (hidden == shouldHide) return;
                hidden = shouldHide;
                quickReturnBar.animate().cancel();
                quickReturnBar.setImportantForAccessibility(hidden
                        ? View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS : View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
                quickReturnBar.animate().translationY(hidden ? -quickReturnBar.getHeight() : 0f)
                        .setDuration(160).setInterpolator(new DecelerateInterpolator()).start();
            }
        });
        surface.addOnLayoutChangeListener((v, l, t, r, b, oldL, oldT, oldR, oldB) -> update.run());
    }
}
