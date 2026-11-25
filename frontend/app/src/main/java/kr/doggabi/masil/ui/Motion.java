package kr.doggabi.masil.ui;

import android.animation.ValueAnimator;
import android.view.View;
import android.view.animation.Interpolator;
import android.view.animation.PathInterpolator;

import kr.doggabi.masil.R;

/**
 * 화면 안의 부분(해설 플레이어·질문 창·장소 상세 등)을 보이고 숨길 때 쓰는 공통 전환.
 *
 * 앱 전체가 같은 속도·곡선을 쓰도록 한곳에 둔다. 들어올 때는 아래에서 살짝 올라오며 나타나고(감속),
 * 나갈 때는 조금 내려가며 더 빨리 사라진다(가속). 같은 목표로 여러 번 불러도 다시 움직이지 않으므로
 * 화면을 자주 다시 그리는 곳(renderData 등)에서 그대로 불러도 된다.
 * 화면이 아직 그려지기 전이거나 기기 설정에서 애니메이션을 껐으면 바로 바꾼다.
 */
public final class Motion {
    public static final long ENTER_MS = 280;
    public static final long EXIT_MS = 180;
    /** Material 3 emphasized decelerate / accelerate */
    private static final Interpolator ENTER = new PathInterpolator(0.05f, 0.7f, 0.1f, 1f);
    private static final Interpolator EXIT = new PathInterpolator(0.3f, 0f, 0.8f, 0.15f);

    public enum Kind {
        /** 겹쳐 흐려지기만 한다. */
        FADE(0),
        /** 카드·작은 줄: 16dp 올라오며 나타난다. */
        RISE(16),
        /** 화면을 덮는 창: 48dp 올라오며 나타난다. */
        SHEET(48);

        final int offsetDp;

        Kind(int offsetDp) {
            this.offsetDp = offsetDp;
        }
    }

    private Motion() {
    }

    public static void setVisible(View view, boolean visible, Kind kind) {
        Object target = view.getTag(R.id.motion_target);
        boolean moving = target != null;
        if (moving && (Boolean) target == visible) return;
        if (!moving && (view.getVisibility() == View.VISIBLE) == visible) return;
        view.animate().cancel();
        if (!view.isAttachedToWindow() || !view.isLaidOut() || !ValueAnimator.areAnimatorsEnabled()) {
            settle(view, visible);
            return;
        }
        float offset = kind.offsetDp * view.getResources().getDisplayMetrics().density;
        view.setTag(R.id.motion_target, visible);
        if (visible) {
            if (view.getVisibility() != View.VISIBLE) {
                view.setAlpha(0f);
                view.setTranslationY(offset);
                view.setVisibility(View.VISIBLE);
            }
            view.animate().alpha(1f).translationY(0f).setDuration(ENTER_MS).setInterpolator(ENTER)
                    .withEndAction(() -> settle(view, true)).start();
        } else {
            view.animate().alpha(0f).translationY(offset).setDuration(EXIT_MS).setInterpolator(EXIT)
                    .withEndAction(() -> settle(view, false)).start();
        }
    }

    /** 움직이지 않고 바로 바꾼다. 움직이던 중이면 멈춘다. */
    public static void setVisibleNow(View view, boolean visible) {
        view.animate().cancel();
        settle(view, visible);
    }

    private static void settle(View view, boolean visible) {
        view.setTag(R.id.motion_target, null);
        view.setAlpha(1f);
        view.setTranslationY(0f);
        view.setVisibility(visible ? View.VISIBLE : View.GONE);
    }
}
