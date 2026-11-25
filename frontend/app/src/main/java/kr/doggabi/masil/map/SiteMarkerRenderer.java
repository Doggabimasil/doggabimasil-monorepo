package kr.doggabi.masil.map;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.PointF;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import androidx.core.content.ContextCompat;
import com.naver.maps.geometry.LatLng;
import com.naver.maps.map.NaverMap;
import com.naver.maps.map.overlay.Marker;
import com.naver.maps.map.overlay.OverlayImage;
import java.util.*;
import java.util.function.Consumer;
import kr.doggabi.masil.R;
import kr.doggabi.masil.site.Site;

/** Registry belongs to a view, never to the retained model. */
final class SiteMarkerRenderer {
    private final Map<String, Marker> markers = new HashMap<>();
    private final Context context;
    private final Map<String, MarkerIcon> icons = new HashMap<>();
    private final int text, halo;
    SiteMarkerRenderer(Context context) {
        this.context = context;
        text = ContextCompat.getColor(context, R.color.text_primary);
        halo = ContextCompat.getColor(context, R.color.bg_base);
    }
    void render(NaverMap map, List<Site> sites, String candidate, List<HeritagePoint> points, Consumer<String> select) {
        Set<String> wanted = new HashSet<>();
        for (Site site : sites) wanted.add(site.siteId);
        for (String id : new HashSet<>(markers.keySet())) if (!wanted.contains(id)) markers.remove(id).setMap(null);
        for (Site site : sites) {
            Marker marker = markers.get(site.siteId);
            if (marker == null) {
                marker = new Marker(); markers.put(site.siteId, marker);
                marker.setHideCollidedSymbols(true);
                marker.setForceShowIcon(true);
                marker.setForceShowCaption(true);
                marker.setHideCollidedCaptions(true);
                marker.setIconPerspectiveEnabled(false);
                marker.setCaptionPerspectiveEnabled(false);
                marker.setFlat(false);
                marker.setOnClickListener(overlay -> { select.accept(site.siteId); return true; });
            }
            SiteMapCoordinates.Position position = SiteMapCoordinates.resolve(site, points);
            marker.setPosition(new LatLng(position.lat, position.lng));
            boolean selected = site.siteId.equals(candidate);
            String iconKey = site.siteId + ":" + selected;
            MarkerIcon icon = icons.get(iconKey);
            if (icon == null) {
                icon = icon(site.siteId, kr.doggabi.masil.site.SiteNames.site(context, site.siteId, site.name), selected);
                icons.put(iconKey, icon);
            }
            marker.setIcon(icon.image);
            marker.setWidth(icon.width);
            marker.setHeight(icon.height);
            marker.setAnchor(new PointF(0.5f, icon.anchorY));
            marker.setCaptionText("");
            marker.setSubCaptionText("");
            marker.setZIndex(site.siteId.equals(candidate) ? 1 : 0); marker.setMap(map);
        }
    }
    void clear() {
        for (Marker marker : markers.values()) { marker.setOnClickListener(null); marker.setMap(null); }
        markers.clear();
        icons.clear();
    }
    private MarkerIcon icon(String siteId, String name, boolean selected) {
        float dp = context.getResources().getDisplayMetrics().density;
        // Flame portion: 44×40dp. Capsule label: at least 52×20dp below, with 4dp gap.
        int flameW = Math.round(44 * dp), flameH = Math.round(40 * dp);
        // 긴 영어·중국어 이름("Jeongneung")이 잘리지 않도록 이름표 폭을 글자 폭에 맞춰 늘린다(최소 52dp).
        android.graphics.Paint measure = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        measure.setTextSize(11 * context.getResources().getDisplayMetrics().scaledDensity);
        int labelW = (int) Math.ceil(measure.measureText(name != null ? name : "")) + Math.round(16 * dp);
        int capsuleW = Math.max(Math.round(52 * dp), labelW), capsuleH = Math.round(20 * dp);
        int gap = Math.round(4 * dp);
        int outerW = Math.max(flameW, capsuleW);
        int outerH = flameH + gap + capsuleH;

        FrameLayout frame = new FrameLayout(context);
        frame.setLayoutParams(new FrameLayout.LayoutParams(outerW, outerH));
        frame.setMinimumWidth(outerW); frame.setMinimumHeight(outerH);

        // Flame sub-frame (keeps glow bounded to the icon area)
        FrameLayout flameFrame = new FrameLayout(context);
        if (selected) {
            int accent = ContextCompat.getColor(context, R.color.accent_dokkaebi);
            GradientDrawable glow = new GradientDrawable();
            glow.setShape(GradientDrawable.OVAL);
            glow.setGradientType(GradientDrawable.RADIAL_GRADIENT);
            glow.setGradientRadius(flameW / 2f);
            glow.setColors(new int[]{androidx.core.graphics.ColorUtils.setAlphaComponent(accent, 70),
                    androidx.core.graphics.ColorUtils.setAlphaComponent(accent, 0)});
            flameFrame.setBackground(glow);
        }
        ImageView image = new ImageView(context);
        image.setImageResource(SiteArtwork.marker(siteId));
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        flameFrame.addView(image, new FrameLayout.LayoutParams(Math.round(40 * dp), Math.round(36 * dp), Gravity.CENTER));
        frame.addView(flameFrame, new FrameLayout.LayoutParams(flameW, flameH, Gravity.TOP | Gravity.CENTER_HORIZONTAL));

        // Render flame portion to bitmap
        frame.measure(
                View.MeasureSpec.makeMeasureSpec(outerW, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(flameH, View.MeasureSpec.EXACTLY));
        frame.layout(0, 0, outerW, flameH);
        Bitmap bmp = Bitmap.createBitmap(outerW, outerH, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bmp);
        frame.draw(canvas);

        // Capsule: draw background + text directly with Paint (TextView.draw unreliable off-window)
        int capsuleLeft = (outerW - capsuleW) / 2;
        int capsuleTop = flameH + gap;
        android.graphics.RectF rect = new android.graphics.RectF(
                capsuleLeft, capsuleTop, capsuleLeft + capsuleW, capsuleTop + capsuleH);
        android.graphics.Paint bgPaint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        bgPaint.setColor(ContextCompat.getColor(context, R.color.bg_base));
        canvas.drawRoundRect(rect, capsuleH / 2f, capsuleH / 2f, bgPaint);
        android.graphics.Paint strokePaint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        strokePaint.setStyle(android.graphics.Paint.Style.STROKE);
        strokePaint.setStrokeWidth(dp);
        strokePaint.setColor(selected ? ContextCompat.getColor(context, R.color.accent_dokkaebi) : halo);
        canvas.drawRoundRect(rect, capsuleH / 2f, capsuleH / 2f, strokePaint);
        android.graphics.Paint textPaint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        textPaint.setColor(selected ? ContextCompat.getColor(context, R.color.accent_dokkaebi) : text);
        textPaint.setTextSize(11 * context.getResources().getDisplayMetrics().scaledDensity);
        textPaint.setTextAlign(android.graphics.Paint.Align.CENTER);
        android.graphics.Paint.FontMetrics fm = textPaint.getFontMetrics();
        float textY = capsuleTop + capsuleH / 2f - (fm.ascent + fm.descent) / 2f;
        // Clip text to capsule width with padding
        int padH = Math.round(8 * dp);
        canvas.save();
        canvas.clipRect(capsuleLeft + padH, capsuleTop, capsuleLeft + capsuleW - padH, capsuleTop + capsuleH);
        canvas.drawText(name != null ? name : "", capsuleLeft + capsuleW / 2f, textY, textPaint);
        canvas.restore();

        // Anchor at bottom of flame area so the icon tip sits on the map point
        float anchorY = (float) flameH / outerH;
        return new MarkerIcon(OverlayImage.fromBitmap(bmp), outerW, outerH, anchorY);
    }
    private static final class MarkerIcon {
        final OverlayImage image;
        final int width, height;
        final float anchorY;
        MarkerIcon(OverlayImage image, int width, int height, float anchorY) {
            this.image = image; this.width = width; this.height = height; this.anchorY = anchorY;
        }
    }
}
