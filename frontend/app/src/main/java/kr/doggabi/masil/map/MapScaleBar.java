package kr.doggabi.masil.map;

import android.content.Context;

import com.naver.maps.map.NaverMap;

final class MapScaleBar {
    private final int minimumWidthPx;

    MapScaleBar(Context context) {
        minimumWidthPx = context.getResources().getDimensionPixelSize(
                com.naver.maps.map.R.dimen.navermap_scale_bar_min_width);
    }

    boolean isTwoKilometersOrCloser(NaverMap map) {
        // The SDK rounds the distance covered by its minimum bar width down to a 1/2/5 step.
        // The first displayed value beyond 2 km is 5 km.
        double distanceMeters = map.getProjection().getMetersPerPixel() * minimumWidthPx;
        return distanceMeters < 5_000;
    }
}
