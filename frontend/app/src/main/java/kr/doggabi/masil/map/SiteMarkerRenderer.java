package kr.doggabi.masil.map;

import android.content.Context;
import android.graphics.PointF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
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
    void render(NaverMap map, List<Site> sites, String candidate, Consumer<String> select) {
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
                marker.setOnClickListener(overlay -> { select.accept(site.siteId); return true; });
            }
            marker.setPosition(new LatLng(site.lat, site.lng));
            boolean selected = site.siteId.equals(candidate);
            String iconKey = site.name + ":" + selected;
            MarkerIcon icon = icons.get(iconKey);
            if (icon == null) {
                icon = icon(site.name, selected);
                icons.put(iconKey, icon);
            }
            marker.setIcon(icon.image);
            marker.setAnchor(icon.anchor);
            marker.setZIndex(site.siteId.equals(candidate) ? 1 : 0); marker.setMap(map);
        }
    }
    void clear() {
        for (Marker marker : markers.values()) { marker.setOnClickListener(null); marker.setMap(null); }
        markers.clear();
        icons.clear();
    }
    private MarkerIcon icon(String name, boolean selected) {
        float density = context.getResources().getDisplayMetrics().density;
        FrameLayout frame = new FrameLayout(context);
        int size = Math.round(28 * density);
        frame.setLayoutParams(new FrameLayout.LayoutParams(size, size));
        frame.setMinimumWidth(size); frame.setMinimumHeight(size);
        GradientDrawable background = new GradientDrawable(); background.setShape(GradientDrawable.OVAL);
        background.setColor(ContextCompat.getColor(context, R.color.bg_surface));
        background.setStroke(Math.round((selected ? 3 : 1.5f) * density), ContextCompat.getColor(context, R.color.accent_dokkaebi));
        frame.setBackground(background);
        ImageView image = new ImageView(context); image.setImageResource(R.drawable.map_pin_flame);
        int flame = Math.round(8.12f * density);
        frame.addView(image, new FrameLayout.LayoutParams(flame, flame, Gravity.CENTER));
        // Keep heritage names attached to their overlay when the basemap style or label density changes.
        // Basemap region/station/road labels remain enabled independently.
        LinearLayout label = new LinearLayout(context);
        label.setOrientation(LinearLayout.VERTICAL);
        label.setGravity(Gravity.CENTER_HORIZONTAL);
        label.addView(frame, new LinearLayout.LayoutParams(size, size));
        TextView caption = new TextView(context);
        caption.setText(name);
        caption.setSingleLine(true);
        caption.setTextSize(14);
        caption.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        caption.setTextColor(text);
        caption.setShadowLayer(3 * density, 0, 0, halo);
        int padding = Math.round(4 * density);
        caption.setPadding(padding, padding, padding, padding);
        label.addView(caption, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        OverlayImage imageWithName = OverlayImage.fromView(label);
        return new MarkerIcon(imageWithName, new PointF(0.5f, (float) size / label.getMeasuredHeight()));
    }
    private static final class MarkerIcon {
        final OverlayImage image;
        final PointF anchor;
        MarkerIcon(OverlayImage image, PointF anchor) { this.image = image; this.anchor = anchor; }
    }
}
