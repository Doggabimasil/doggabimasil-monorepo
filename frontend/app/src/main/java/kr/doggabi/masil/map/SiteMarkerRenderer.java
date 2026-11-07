package kr.doggabi.masil.map;

import android.content.Context;
import android.graphics.PointF;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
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
                icon = icon(site.siteId, selected);
                icons.put(iconKey, icon);
            }
            marker.setIcon(icon.image);
            marker.setWidth(icon.width);
            marker.setHeight(icon.height);
            marker.setAnchor(new PointF(0.5f, 0.9f));
            marker.setCaptionText(site.name);
            marker.setCaptionTextSize(12);
            marker.setCaptionColor(selected ? ContextCompat.getColor(context, R.color.accent_dokkaebi) : text);
            marker.setCaptionHaloColor(halo);
            marker.setCaptionOffset(Math.round(2 * context.getResources().getDisplayMetrics().density));
            marker.setSubCaptionText("JEONGNEUNG".equals(site.siteId) && !points.isEmpty()
                    ? context.getString(R.string.map_nearby_summary, points.size()) : "");
            marker.setSubCaptionTextSize(10);
            marker.setSubCaptionColor(ContextCompat.getColor(context, R.color.accent_dokkaebi));
            marker.setSubCaptionHaloColor(halo);
            marker.setZIndex(site.siteId.equals(candidate) ? 1 : 0); marker.setMap(map);
        }
    }
    void clear() {
        for (Marker marker : markers.values()) { marker.setOnClickListener(null); marker.setMap(null); }
        markers.clear();
        icons.clear();
    }
    private MarkerIcon icon(String siteId, boolean selected) {
        float density = context.getResources().getDisplayMetrics().density;
        FrameLayout frame = new FrameLayout(context);
        int width = Math.round(44 * density), height = Math.round(40 * density);
        frame.setLayoutParams(new FrameLayout.LayoutParams(width, height));
        frame.setMinimumWidth(width); frame.setMinimumHeight(height);
        if (selected) {
            int accent = ContextCompat.getColor(context, R.color.accent_dokkaebi);
            GradientDrawable glow = new GradientDrawable();
            glow.setShape(GradientDrawable.OVAL);
            glow.setGradientType(GradientDrawable.RADIAL_GRADIENT);
            glow.setGradientRadius(width / 2f);
            glow.setColors(new int[]{androidx.core.graphics.ColorUtils.setAlphaComponent(accent, 70),
                    androidx.core.graphics.ColorUtils.setAlphaComponent(accent, 0)});
            frame.setBackground(glow);
        }
        ImageView image = new ImageView(context); image.setImageResource(SiteArtwork.marker(siteId));
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int iconWidth = Math.round(40 * density);
        int iconHeight = Math.round(36 * density);
        frame.addView(image, new FrameLayout.LayoutParams(iconWidth, iconHeight, Gravity.CENTER));
        // Explicit screen pixels avoid automatic image sizing. Selection and zoom never
        // change icon geometry; the SDK caption is separate from the icon bitmap.
        return new MarkerIcon(OverlayImage.fromView(frame), width, height);
    }
    private static final class MarkerIcon {
        final OverlayImage image;
        final int width, height;
        MarkerIcon(OverlayImage image, int width, int height) { this.image = image; this.width = width; this.height = height; }
    }
}
