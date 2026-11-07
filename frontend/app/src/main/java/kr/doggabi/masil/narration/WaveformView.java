package kr.doggabi.masil.narration;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import kr.doggabi.masil.R;

/**
 * Figma Voice/Waveform(Speaking) 막대. 실시간 진폭은 아직 받지 않으므로
 * 디자인의 고정 막대를 그리고, 재생 중이 아닐 때는 흐리게 표시한다.
 */
public class WaveformView extends View {

    /** Figma 46:1278 막대 높이(40 높이 기준). */
    private static final int[] BAR_HEIGHTS = {
            6, 10, 16, 24, 14, 30, 20, 34, 26, 18, 30, 22, 12,
            28, 36, 24, 16, 30, 20, 12, 22, 16, 10, 8, 6};
    private static final float MAX_BAR = 36f;

    private boolean listening;
    private float inputLevel = .12f;

    public void setListening(boolean value) {
        listening = value;
        paint.setColor(ContextCompat.getColor(getContext(), value ? R.color.narration_accent_dokkaebi : R.color.accent_lantern));
        invalidate();
    }

    /** Recognition RMS controls input bars; output bars are decorative, not a measured amplitude. */
    public void setInputLevel(float rms) {
        inputLevel = Math.max(.12f, Math.min(1f, (rms + 2f) / 12f));
        invalidate();
    }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float barWidth;
    private final float gap;
    private final float radius;

    public WaveformView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        float density = getResources().getDisplayMetrics().density;
        barWidth = 3 * density;
        gap = 4 * density;
        radius = 2 * density;
        paint.setColor(ContextCompat.getColor(context, R.color.accent_lantern));
        setActive(false);
    }

    public void setActive(boolean active) {
        paint.setAlpha(active ? 255 : 90);
        invalidate();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = (int) Math.ceil(BAR_HEIGHTS.length * barWidth + (BAR_HEIGHTS.length - 1) * gap);
        setMeasuredDimension(resolveSize(width, widthMeasureSpec),
                getDefaultSize(getSuggestedMinimumHeight(), heightMeasureSpec));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float centerY = getHeight() / 2f;
        float scale = getHeight() / MAX_BAR;
        float x = 0;
        for (int h : BAR_HEIGHTS) {
            float half = Math.min(getHeight(), h * scale * (listening ? inputLevel : 1f)) / 2f;
            canvas.drawRoundRect(x, centerY - half, x + barWidth, centerY + half, radius, radius, paint);
            x += barWidth + gap;
        }
    }
}
