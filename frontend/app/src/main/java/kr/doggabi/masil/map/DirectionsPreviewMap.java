package kr.doggabi.masil.map;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.View;

import androidx.core.content.res.ResourcesCompat;

import kr.doggabi.masil.R;

/** Renders the Figma route illustration in its original 390 × 326 coordinate space. */
public final class DirectionsPreviewMap extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF bounds = new RectF(0, 0, 390, 326);
    private final RectF backdrop = new RectF();
    private final int primary, muted, dark, accent;
    private final Typeface heading;
    private Bitmap background, path;
    private DirectionsMode mode;

    public DirectionsPreviewMap(Context context, AttributeSet attrs) {
        super(context, attrs);
        primary = context.getColor(R.color.text_primary);
        muted = context.getColor(R.color.text_muted);
        dark = context.getColor(R.color.bg_base);
        accent = context.getColor(R.color.accent_dokkaebi);
        heading = ResourcesCompat.getFont(context, R.font.gowun_batang_bold);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
    }

    void show(DirectionsMode next) {
        if (mode == next) return;
        mode = next;
        if (background == null) {
            background = BitmapFactory.decodeResource(getResources(), R.drawable.route_map_background);
        }
        path = BitmapFactory.decodeResource(getResources(), mode.examplePath);
        setContentDescription(getResources().getString(R.string.directions_preview_recommendation,
                getResources().getString(mode.label)));
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (mode == null) return;
        backdrop.set(0, 0, getWidth(), getHeight());
        paint.setAlpha(100);
        canvas.drawBitmap(background, null, backdrop, paint);
        paint.setAlpha(255);

        int width = getWidth() - getPaddingLeft() - getPaddingRight();
        int height = getHeight() - getPaddingTop() - getPaddingBottom();
        if (width <= 0 || height <= 0) return;
        float scale = Math.min(width / bounds.width(), height / bounds.height());
        canvas.save();
        canvas.translate(getPaddingLeft() + (width - bounds.width() * scale) / 2,
                getPaddingTop() + (height - bounds.height() * scale) / 2);
        canvas.scale(scale, scale);
        canvas.drawBitmap(background, null, bounds, paint);
        label(canvas, R.string.directions_preview_area, 22, 46, muted, 12, Typeface.DEFAULT);
        label(canvas, R.string.directions_preview_road, 12, 191, muted, 11, Typeface.DEFAULT);
        label(canvas, R.string.directions_preview_road_alt, 215, 293, muted, 11, Typeface.DEFAULT);
        label(canvas, R.string.directions_preview_site, 325, 40, accent, 17, heading);
        canvas.drawBitmap(path, null, bounds, paint);
        paint.setColor(primary);
        canvas.drawRoundRect(229, 35, 308, 64, 10, 10, paint);
        label(canvas, R.string.directions_preview_destination, 241, 55, dark, 14, Typeface.DEFAULT_BOLD);
        label(canvas, R.string.directions_preview_departure, 111, 269, primary, 12, Typeface.DEFAULT);
        label(canvas, mode.exampleLegend, 20, 306, muted, 11, Typeface.DEFAULT);
        canvas.restore();
    }

    private void label(Canvas canvas, int text, float x, float baseline, int color, float size,
                       Typeface typeface) {
        paint.setColor(color);
        paint.setTextSize(size);
        paint.setTypeface(typeface);
        canvas.drawText(getResources().getString(text), x, baseline, paint);
    }
}
