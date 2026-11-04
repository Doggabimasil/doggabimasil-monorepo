package kr.doggabi.masil.map;

import android.content.Context;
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
    private final OverlayImage normal, selected;
    private final int text, halo;
    SiteMarkerRenderer(Context context) {
        normal = icon(context, false); selected = icon(context, true);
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
                marker.setOnClickListener(overlay -> { select.accept(site.siteId); return true; });
            }
            marker.setPosition(new LatLng(site.lat, site.lng));
            marker.setCaptionText(site.name); marker.setCaptionTextSize(14);
            marker.setCaptionColor(text); marker.setCaptionHaloColor(halo);
            marker.setIcon(site.siteId.equals(candidate) ? selected : normal);
            marker.setZIndex(site.siteId.equals(candidate) ? 1 : 0); marker.setMap(map);
        }
    }
    void clear() {
        for (Marker marker : markers.values()) { marker.setOnClickListener(null); marker.setMap(null); }
        markers.clear();
    }
    private OverlayImage icon(Context context, boolean selected) {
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
        return OverlayImage.fromView(frame);
    }
}
