package kr.doggabi.masil.map;

import android.content.Context;
import androidx.core.content.ContextCompat;
import com.naver.maps.geometry.LatLng;
import com.naver.maps.map.NaverMap;
import com.naver.maps.map.overlay.Marker;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import kr.doggabi.masil.R;

/** Secondary landmarks use SDK markers and never dispatch place/session selection. */
final class HeritagePointRenderer {
    static final double MIN_ZOOM = 16;
    private final List<Marker> markers = new ArrayList<>();

    HeritagePointRenderer(Context context, List<HeritagePoint> points, Consumer<HeritagePoint> select) {
        for (HeritagePoint point : points) {
            Marker marker = new Marker(new LatLng(point.lat, point.lng));
            marker.setWidth(Math.round(20 * context.getResources().getDisplayMetrics().density));
            marker.setHeight(Math.round(28 * context.getResources().getDisplayMetrics().density));
            marker.setIconTintColor(ContextCompat.getColor(context, R.color.text_primary));
            marker.setCaptionText(point.name);
            marker.setCaptionTextSize(12);
            marker.setCaptionColor(ContextCompat.getColor(context, R.color.text_primary));
            marker.setCaptionHaloColor(ContextCompat.getColor(context, R.color.bg_base));
            marker.setMinZoom(MIN_ZOOM);
            marker.setHideCollidedSymbols(false);
            marker.setZIndex(2);
            marker.setOnClickListener(overlay -> { select.accept(point); return true; });
            markers.add(marker);
        }
    }

    void render(NaverMap map, boolean visible) {
        for (Marker marker : markers) marker.setMap(visible ? map : null);
    }

    void clear() {
        for (Marker marker : markers) {
            marker.setMap(null);
            marker.setOnClickListener(null);
        }
        markers.clear();
    }
}
