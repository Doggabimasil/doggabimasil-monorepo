package kr.doggabi.masil.map;

import android.content.Context;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.ViewConfiguration;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.widget.NestedScrollView;

/**
 * 지도 아래 장소 미리보기 카드. 맨 위까지 스크롤된 상태에서 아래로 끌면 카드가 손가락을 따라 내려가고,
 * 높이의 30% 넘게 내리거나 아래로 빠르게 튕기면 사라진다. 덜 내리면 제자리로 돌아온다.
 * 버튼 위에서 시작한 끌기도 세로로 충분히 움직이면 카드 끌기로 가로챈다(가볍게 누르면 버튼이 눌린다).
 */
public class SwipeDismissScrollView extends NestedScrollView {

    public interface OnDismissListener { void onDismissed(); }

    private static final float DISMISS_FRACTION = 0.3f;
    private static final float DISMISS_VELOCITY_DP = 900f;

    private final int touchSlop;
    private final float dismissVelocity;
    @Nullable private OnDismissListener listener;
    @Nullable private VelocityTracker velocity;
    private float downX, downY;
    private boolean dragging;

    public SwipeDismissScrollView(@NonNull Context context) { this(context, null); }

    public SwipeDismissScrollView(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        dismissVelocity = DISMISS_VELOCITY_DP * context.getResources().getDisplayMetrics().density;
    }

    public void setOnDismissListener(@Nullable OnDismissListener listener) { this.listener = listener; }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        if (ev.getActionMasked() == MotionEvent.ACTION_DOWN) {
            animate().cancel();
            downX = ev.getRawX();
            downY = ev.getRawY();
            dragging = false;
        } else if (ev.getActionMasked() == MotionEvent.ACTION_MOVE && shouldStartDrag(ev)) {
            startDrag(ev);
            return true;
        }
        return dragging || super.onInterceptTouchEvent(ev);
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (!dragging) {
            if (ev.getActionMasked() == MotionEvent.ACTION_DOWN) {
                downX = ev.getRawX();
                downY = ev.getRawY();
            } else if (ev.getActionMasked() == MotionEvent.ACTION_MOVE && shouldStartDrag(ev)) {
                startDrag(ev);
                return true;
            }
            return super.onTouchEvent(ev);
        }
        track(ev);
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_MOVE:
                setTranslationY(Math.max(0f, ev.getRawY() - downY));
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                float speed = 0f;
                if (velocity != null) {
                    velocity.computeCurrentVelocity(1000);
                    speed = velocity.getYVelocity();
                    velocity.recycle();
                    velocity = null;
                }
                dragging = false;
                boolean dismiss = ev.getActionMasked() == MotionEvent.ACTION_UP
                        && (getTranslationY() > getHeight() * DISMISS_FRACTION || speed > dismissVelocity);
                if (dismiss) {
                    animate().translationY(getHeight()).setDuration(180).withEndAction(() -> {
                        if (listener != null) listener.onDismissed();
                        setTranslationY(0f);
                    }).start();
                } else {
                    animate().translationY(0f).setDuration(180).start();
                }
                break;
            default:
                break;
        }
        return true;
    }

    private boolean shouldStartDrag(MotionEvent ev) {
        if (listener == null || getScrollY() > 0) return false;
        float dy = ev.getRawY() - downY;
        float dx = ev.getRawX() - downX;
        return dy > touchSlop && dy > Math.abs(dx);
    }

    private void startDrag(MotionEvent ev) {
        dragging = true;
        // 처음 끌기 시작한 지점부터 따라오게 해서 카드가 튀지 않게 한다.
        downY = ev.getRawY();
        if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
        if (velocity != null) velocity.recycle();
        velocity = VelocityTracker.obtain();
        track(ev);
    }

    /** 카드가 움직이면 뷰 기준 좌표도 바뀌므로 화면 기준 좌표로 속도를 잰다. */
    private void track(MotionEvent ev) {
        if (velocity == null) return;
        MotionEvent copy = MotionEvent.obtain(ev);
        copy.setLocation(ev.getRawX(), ev.getRawY());
        velocity.addMovement(copy);
        copy.recycle();
    }
}
