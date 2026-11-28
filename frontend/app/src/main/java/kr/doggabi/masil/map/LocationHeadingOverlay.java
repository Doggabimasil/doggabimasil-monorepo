package kr.doggabi.masil.map;

import android.content.Context;
import android.graphics.PointF;

import androidx.annotation.Nullable;

import com.naver.maps.map.NaverMap;
import com.naver.maps.map.overlay.LocationOverlay;
import com.naver.maps.map.overlay.OverlayImage;

import kr.doggabi.masil.R;

final class LocationHeadingOverlay {
    private static final double SMALL_SCALE = .46;
    private final MapScaleBar scaleBar;
    private final float density;
    private OverlayImage icon;
    @Nullable private Float bearing;

    LocationHeadingOverlay(Context context) {
        density = context.getResources().getDisplayMetrics().density;
        scaleBar = new MapScaleBar(context);
    }

    void setBearing(@Nullable NaverMap map, @Nullable Float bearing) {
        this.bearing = bearing;
        if (map == null) return;
        if (bearing != null) map.getLocationOverlay().setBearing(bearing);
        updateZoom(map);
    }

    void updateZoom(NaverMap map) {
        LocationOverlay overlay = map.getLocationOverlay();
        if (bearing == null) {
            if (overlay.getSubIcon() != null) overlay.setSubIcon(null);
            return;
        }

        double zoom = map.getCameraPosition().zoom;
        double scale = scaleBar.isTwoKilometersOrCloser(map)
                ? Math.max(.65, Math.min(1.4, Math.pow(1.28, zoom - 17)))
                : SMALL_SCALE;
        int width = (int) Math.round(42 * density * scale);
        int height = (int) Math.round(38 * density * scale);
        if (overlay.getSubIconWidth() != width) overlay.setSubIconWidth(width);
        if (overlay.getSubIconHeight() != height) overlay.setSubIconHeight(height);
        if (overlay.getSubIcon() == null) {
            if (icon == null) icon = OverlayImage.fromResource(R.drawable.map_location_heading);
            overlay.setSubAnchor(new PointF(.5f, 1f));
            overlay.setSubIcon(icon);
        }
    }
}
