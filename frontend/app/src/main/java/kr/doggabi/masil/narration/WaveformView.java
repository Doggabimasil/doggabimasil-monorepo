package kr.doggabi.masil.narration;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import kr.doggabi.masil.R;

/**
 * Figma Voice/Waveform(Speaking) 막대.
 * 인물이 답할 때는 지금 나오는 목소리의 크기에 맞춰 막대가 움직인다: 가운데 막대가 지금 소리를,
 * 바깥 막대일수록 조금 전의 소리를 보여 줘서 소리가 가운데서 양옆으로 퍼져 나가는 것처럼 보인다.
 * 방문객이 말할 때는 음성 인식이 알려 주는 입력 크기로 막대 전체가 커졌다 작아진다.
 */
public class WaveformView extends View {

    /** 지금 나오는 목소리의 크기(0~1). 크기를 알 수 없는 소리(기기 목소리)는 음수. */
    public interface LevelSource {
        float level();
    }

    /** Figma 46:1278 막대 높이(40 높이 기준). 소리가 가장 클 때의 모양이다. */
    private static final int[] BAR_HEIGHTS = {
            6, 10, 16, 24, 14, 30, 20, 34, 26, 18, 30, 22, 12,
            28, 36, 24, 16, 30, 20, 12, 22, 16, 10, 8, 6};
    private static final float MAX_BAR = 36f;
    /** 조용할 때 남는 점의 높이(MAX_BAR 기준). */
    private static final float DOT = 5f;
    /** 가운데에서 한 칸 바깥으로 퍼지는 데 걸리는 시간. */
    private static final long SPREAD_MS = 28;

    private boolean listening;
    private float inputLevel = .12f;

    private boolean speaking;
    @Nullable private LevelSource output;
    /** 가운데(0)에서 가장자리로 가며 조금씩 예전의 소리 크기. */
    private final float[] spread = new float[BAR_HEIGHTS.length / 2 + 1];
    private float shown;
    private long lastSpread;
    private long lastFrame;
    /** 막대마다 지금 그리는 높이(0~1). 목표 높이를 바로 따르지 않고 부드럽게 따라가서 덜 떨린다. */
    private final float[] bars = new float[BAR_HEIGHTS.length];
    /** 막대마다 조금씩 다른 흔들림 위상: 모든 막대가 똑같이 움직이면 기계적으로 보인다. */
    private final float[] phase = new float[BAR_HEIGHTS.length];
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Runnable frame = this::onFrame;

    public void setListening(boolean value) {
        listening = value;
        paint.setColor(ContextCompat.getColor(getContext(), value ? R.color.narration_accent_dokkaebi : R.color.accent_lantern));
        invalidate();
    }

    /** Recognition RMS controls input bars. */
    public void setInputLevel(float rms) {
        inputLevel = Math.max(.12f, Math.min(1f, (rms + 2f) / 12f));
        invalidate();
    }

    /**
     * 인물이 답하는 동안 켠다. source는 화면이 그려질 때마다 읽으며, 끄면 디자인의 고정 막대로 돌아간다.
     * 기기에서 애니메이션을 꺼 둔 사용자에게는 움직이지 않는 막대를 그대로 보여 준다.
     */
    public void setSpeaking(boolean value, @Nullable LevelSource source) {
        boolean animate = value && source != null && animationsEnabled();
        output = animate ? source : null;
        if (animate == speaking) return;
        speaking = animate;
        removeCallbacks(frame);
        if (speaking) {
            java.util.Arrays.fill(spread, 0f);
            java.util.Arrays.fill(bars, 0f);
            shown = 0f;
            lastSpread = lastFrame = SystemClock.uptimeMillis();
            postOnAnimation(frame);
        }
        invalidate();
    }

    private boolean animationsEnabled() {
        return Settings.Global.getFloat(getContext().getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f;
    }

    private void onFrame() {
        LevelSource source = output;
        if (!speaking || source == null || !isAttachedToWindow()) return;
        long now = SystemClock.uptimeMillis();
        float dt = Math.min(64f, Math.max(1f, now - lastFrame));
        lastFrame = now;
        float level = source.level();
        if (level < 0f) level = unmeasured(now);
        // 커질 때는 빨리(약 45ms) 따라가고 작아질 때는 천천히(약 160ms) 내려와야 말소리처럼 보인다.
        shown += (level - shown) * ease(dt, level > shown ? 45f : 160f);
        while (now - lastSpread >= SPREAD_MS) {
            System.arraycopy(spread, 0, spread, 1, spread.length - 1);
            lastSpread += SPREAD_MS;
        }
        spread[0] = shown;
        int center = BAR_HEIGHTS.length / 2;
        double t = now / 1000.0;
        for (int i = 0; i < bars.length; i++) {
            // 막대마다 느리게 다른 흔들림(±12%)을 얹고, 조용할 때도 아주 작게 숨 쉬듯 움직인다.
            float wobble = (float) (0.88 + 0.12 * Math.sin(t * (5.3 + (i % 5) * 0.9) + phase[i]));
            float breathing = (float) (0.04 * (0.5 + 0.5 * Math.sin(t * 2.1 + i * 0.45)));
            float target = Math.min(1f, spread[Math.abs(i - center)] * wobble + breathing);
            bars[i] += (target - bars[i]) * ease(dt, target > bars[i] ? 55f : 140f);
        }
        invalidate();
        postOnAnimation(frame);
    }

    /** dt 동안 시간 상수 tau(ms)로 목표에 다가가는 비율. 화면 주사율이 달라도 같은 빠르기로 움직인다. */
    private static float ease(float dt, float tau) {
        return (float) (1 - Math.exp(-dt / tau));
    }

    /** 크기를 잴 수 없는 목소리(기기 목소리)는 말하는 속도쯤으로 오르내리는 값을 쓴다. */
    private static float unmeasured(long now) {
        double t = now / 1000.0;
        double syllables = Math.abs(Math.sin(t * Math.PI * 3.1));
        double phrase = .55 + .45 * Math.sin(t * Math.PI * .7 + 1.3);
        return (float) Math.max(0, Math.min(1, .25 + .75 * syllables * phrase));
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
        glow.setColor(ContextCompat.getColor(context, R.color.accent_lantern));
        glow.setMaskFilter(new android.graphics.BlurMaskFilter(4 * density, android.graphics.BlurMaskFilter.Blur.NORMAL));
        java.util.Random seed = new java.util.Random(7);
        for (int i = 0; i < phase.length; i++) phase[i] = (float) (seed.nextDouble() * Math.PI * 2);
        // 빛 번짐(BlurMaskFilter)은 하드웨어 가속에서 그려지지 않으므로 이 막대만 소프트웨어로 그린다(작은 영역이라 가볍다).
        setLayerType(LAYER_TYPE_SOFTWARE, null);
        setActive(false);
    }

    public void setActive(boolean active) {
        paint.setAlpha(active ? 255 : 90);
        invalidate();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (speaking) {
            lastSpread = SystemClock.uptimeMillis();
            removeCallbacks(frame);
            postOnAnimation(frame);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(frame);
        super.onDetachedFromWindow();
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
        int center = BAR_HEIGHTS.length / 2;
        int baseAlpha = paint.getAlpha();
        float x = 0;
        for (int i = 0; i < BAR_HEIGHTS.length; i++) {
            float bar = BAR_HEIGHTS[i];
            float amount = 1f;
            if (listening) {
                bar *= inputLevel;
            } else if (speaking) {
                amount = bars[i];
                bar = DOT + Math.max(0f, bar - DOT) * amount;
            }
            float half = Math.min(getHeight(), bar * scale) / 2f;
            if (speaking && !listening) {
                // 큰 소리의 막대일수록 밝고 은은하게 빛난다. 가장자리 막대는 조금 흐리게 해 가운데로 모아 보이게 한다.
                float edge = 1f - 0.35f * Math.abs(i - center) / (float) center;
                int alpha = Math.round(baseAlpha * edge * (0.55f + 0.45f * amount));
                if (amount > 0.25f) {
                    glow.setAlpha(Math.round(70 * edge * (amount - 0.25f) / 0.75f));
                    canvas.drawRoundRect(x - radius, centerY - half - radius, x + barWidth + radius,
                            centerY + half + radius, radius * 2, radius * 2, glow);
                }
                paint.setAlpha(alpha);
            }
            canvas.drawRoundRect(x, centerY - half, x + barWidth, centerY + half, radius, radius, paint);
            x += barWidth + gap;
        }
        paint.setAlpha(baseAlpha);
    }
}
