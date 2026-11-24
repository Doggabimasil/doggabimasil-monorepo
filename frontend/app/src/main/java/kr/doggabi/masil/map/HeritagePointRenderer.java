package kr.doggabi.masil.map;

import android.content.Context;
import androidx.core.content.ContextCompat;
import com.naver.maps.geometry.LatLng;
import com.naver.maps.map.NaverMap;
import com.naver.maps.map.overlay.Marker;
import com.naver.maps.map.overlay.Align;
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
            android.widget.ImageView icon = new android.widget.ImageView(context);
            int size = Math.round((point.isFacility() ? 22 : 24) * density);
            icon.setLayoutParams(new android.view.ViewGroup.LayoutParams(size, size));
            icon.setImageResource(!point.isFacility() ? R.drawable.map_landmark_point
                    : "TOILET".equals(point.kind) ? R.drawable.map_facility_toilet
                    : "REST_AREA".equals(point.kind) ? R.drawable.map_facility_rest : R.drawable.map_facility_ticket);
            marker.setIcon(com.naver.maps.map.overlay.OverlayImage.fromView(icon));
            marker.setWidth(size);
            marker.setHeight(size);
            marker.setAnchor(new android.graphics.PointF(0.5f, 0.5f));
            marker.setIconPerspectiveEnabled(false);
            marker.setCaptionText(kr.doggabi.masil.site.PlaceNames.of(context, point.name));
            marker.setCaptionTextSize(11);
            marker.setCaptionOffset(Math.round(2 * density));
            if ("UIREUNG-KING-TOMB".equals(point.id)) {
                marker.setCaptionAligns(Align.Left);
                marker.setCaptionOffset(Math.round(12 * density));
            } else if ("UIREUNG-QUEEN-TOMB".equals(point.id)) {
                marker.setCaptionAligns(Align.Right);
                marker.setCaptionOffset(Math.round(12 * density));
            } else if ("UIREUNG-TOILET".equals(point.id))
                marker.setCaptionAligns(Align.Left, Align.Top, Align.Bottom);
            else if ("JEONGNEUNG-GEUMCHEONGYO".equals(point.id))
                marker.setCaptionAligns(Align.Left, Align.Top, Align.Bottom, Align.Right);
            else if (point.isFacility())
                marker.setCaptionAligns(Align.Right, Align.Bottom, Align.Top, Align.Left);
            else
                marker.setCaptionAligns(Align.Top, Align.Left, Align.Right, Align.Bottom);
            marker.setHideCollidedCaptions(true);
            marker.setCaptionColor(ContextCompat.getColor(context, point.isFacility() ? R.color.accent_dokkaebi : R.color.text_primary));
            marker.setCaptionHaloColor(ContextCompat.getColor(context, R.color.bg_base));
            // At Uireung, zoom 17 is the 20m scale-bar view; keep only the two tombs detailed.
            boolean detailedTomb = "UIREUNG-KING-TOMB".equals(point.id)
                    || "UIREUNG-QUEEN-TOMB".equals(point.id);
            marker.setMinZoom(detailedTomb ? 17 : MIN_ZOOM);
            marker.setHideCollidedSymbols(true);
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
            entry.getValue().setMap(visible && site != null && !duplicate ? map : null);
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
