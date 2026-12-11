package kr.doggabi.masil.map;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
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
    private final Map<String, SiteMarker> markers = new HashMap<>();
    private final Set<String> highlighted = new HashSet<>();
    private final Context context;
    private final MapScaleBar scaleBar;
    private final Map<String, MarkerIcon> icons = new HashMap<>();
    private final int text, halo;
    private final MarkerIcon dot, selectedDot;
    private double lastZoom = Double.NaN;
    private boolean lastDetailed;
    SiteMarkerRenderer(Context context) {
        this.context = context;
        scaleBar = new MapScaleBar(context);
        text = ContextCompat.getColor(context, R.color.text_primary);
        halo = ContextCompat.getColor(context, R.color.bg_base);
        dot = dotIcon(false);
        selectedDot = dotIcon(true);
    }
    void render(NaverMap map, List<Site> sites, String candidate, List<HeritagePoint> points, Consumer<String> select) {
        Set<String> wanted = new HashSet<>();
        for (Site site : sites) wanted.add(site.siteId);
        for (String id : new HashSet<>(markers.keySet())) {
            if (!wanted.contains(id)) {
                highlighted.remove(id);
                markers.remove(id).marker().setMap(null);
            }
        }
        lastZoom = map.getCameraPosition().zoom;
        lastDetailed = scaleBar.isTwoKilometersOrCloser(map);
        for (Site site : sites) {
            SiteMarker existing = markers.get(site.siteId);
            Marker marker = existing == null ? null : existing.marker();
            if (marker == null) {
                marker = new Marker();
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
            SiteMarker entry = new SiteMarker(site.siteId, marker, icon, selected ? selectedDot : dot);
            markers.put(site.siteId, entry);
            applyZoom(entry, lastZoom, lastDetailed);
            marker.setZIndex(selected ? 1 : 0);
            if (marker.getMap() != map) marker.setMap(map);
        }
    }

    void updateZoom(NaverMap map) {
        double zoom = map.getCameraPosition().zoom;
        boolean detailed = scaleBar.isTwoKilometersOrCloser(map);
        if (detailed == lastDetailed && (!detailed || zoom == lastZoom)) return;
        lastZoom = zoom;
        lastDetailed = detailed;
        for (SiteMarker entry : markers.values()) applyZoom(entry, zoom, detailed);
    }

    private void applyZoom(SiteMarker entry, double zoom, boolean detailed) {
        MarkerIcon icon = detailed ? entry.detail() : entry.dot();
        double scale = detailed ? Math.max(.72, Math.min(1.25, Math.pow(1.2, zoom - 16.5))) : 1;
        if (highlighted.contains(entry.siteId())) scale *= 1.3;
        Marker marker = entry.marker();
        if (marker.getIcon() != icon.image) {
            marker.setIcon(icon.image);
            marker.setAnchor(new PointF(.5f, icon.anchorY));
        }
        int width = (int) Math.round(icon.width * scale);
        int height = (int) Math.round(icon.height * scale);
        if (marker.getWidth() != width) marker.setWidth(width);
        if (marker.getHeight() != height) marker.setHeight(height);
    }

    boolean highlightVisible(NaverMap map, int width, int height) {
        for (SiteMarker entry : markers.values()) {
            PointF point = map.getProjection().toScreenLocation(entry.marker().getPosition());
            if (point.x >= 0 && point.x < width && point.y >= 0 && point.y < height) {
                highlighted.add(entry.siteId());
                applyZoom(entry, lastZoom, lastDetailed);
            }
        }
        return !highlighted.isEmpty();
    }

    void clearHighlight() {
        for (String id : new HashSet<>(highlighted)) {
            highlighted.remove(id);
            SiteMarker entry = markers.get(id);
            if (entry != null) applyZoom(entry, lastZoom, lastDetailed);
        }
    }

    void clear() {
        highlighted.clear();
        for (SiteMarker entry : markers.values()) {
            entry.marker().setOnClickListener(null);
            entry.marker().setMap(null);
        }
        markers.clear();
        icons.clear();
    }

    private MarkerIcon dotIcon(boolean selected) {
        float density = context.getResources().getDisplayMetrics().density;
        int size = Math.round((selected ? 20 : 16) * density);
        Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        float center = size / 2f;
        paint.setColor(halo);
        canvas.drawCircle(center, center, center, paint);
        paint.setColor(text);
        canvas.drawCircle(center, center, center - density, paint);
        paint.setColor(ContextCompat.getColor(context, R.color.accent_dokkaebi));
        canvas.drawCircle(center, center, center - 2.5f * density, paint);
        return new MarkerIcon(OverlayImage.fromBitmap(bitmap), size, size, .5f);
    }

    private record SiteMarker(String siteId, Marker marker, MarkerIcon detail, MarkerIcon dot) { }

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
