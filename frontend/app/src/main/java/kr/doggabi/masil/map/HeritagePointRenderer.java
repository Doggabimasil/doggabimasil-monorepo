package kr.doggabi.masil.map;

import android.content.Context;
import androidx.core.content.ContextCompat;
import com.naver.maps.geometry.LatLng;
import com.naver.maps.map.NaverMap;
import com.naver.maps.map.overlay.Marker;
import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;
import kr.doggabi.masil.R;
import kr.doggabi.masil.site.Site;

/** Secondary landmarks use SDK markers and never dispatch place/session selection. */
final class HeritagePointRenderer {
    static final double MIN_ZOOM = 15;
    private final Map<HeritagePoint, Marker> markers = new LinkedHashMap<>();
    private final List<HeritagePoint> points;

    HeritagePointRenderer(Context context, List<HeritagePoint> points, Consumer<HeritagePoint> select) {
        this.points = new ArrayList<>(points);
        for (HeritagePoint point : points) {
            Marker marker = new Marker(new LatLng(point.lat, point.lng));
            float density = context.getResources().getDisplayMetrics().density;
            if (point.isFacility()) {
                android.widget.ImageView icon = new android.widget.ImageView(context);
                int size = Math.round(24 * density);
                icon.setLayoutParams(new android.view.ViewGroup.LayoutParams(size, size));
                icon.setImageResource("TOILET".equals(point.kind) ? R.drawable.map_facility_toilet : R.drawable.map_facility_ticket);
                marker.setIcon(com.naver.maps.map.overlay.OverlayImage.fromView(icon));
                marker.setWidth(size);
                marker.setHeight(size);
            } else {
                marker.setWidth(Math.round(20 * density));
                marker.setHeight(Math.round(28 * density));
                marker.setIconTintColor(ContextCompat.getColor(context, R.color.text_primary));
            }
            marker.setIconPerspectiveEnabled(false);
            marker.setCaptionText(point.name);
            marker.setCaptionTextSize(12);
            marker.setCaptionColor(ContextCompat.getColor(context, point.isFacility() ? R.color.accent_dokkaebi : R.color.text_primary));
            marker.setCaptionHaloColor(ContextCompat.getColor(context, R.color.bg_base));
            marker.setMinZoom(MIN_ZOOM);
            marker.setHideCollidedSymbols(false);
            marker.setZIndex(2);
            marker.setOnClickListener(overlay -> { select.accept(point); return true; });
            markers.put(point, marker);
        }
    }

    void render(NaverMap map, boolean visible, List<Site> sites) {
        for (Map.Entry<HeritagePoint, Marker> entry : markers.entrySet()) {
            HeritagePoint point = entry.getKey();
            Site site = MapSelection.find(sites, point.siteId);
            boolean duplicate = site != null && SiteMapCoordinates.sharesRepresentativeMarker(site, point, points);
            entry.getValue().setMap(visible && !duplicate ? map : null);
        }
    }

    void clear() {
        for (Marker marker : markers.values()) {
            marker.setMap(null);
            marker.setOnClickListener(null);
        }
        markers.clear();
    }
}
