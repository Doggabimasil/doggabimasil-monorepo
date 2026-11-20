package kr.doggabi.masil.map;

import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

import kr.doggabi.masil.R;
import kr.doggabi.masil.site.Site;

enum SiteListSort {
    ACCURACY(R.string.site_sort_accuracy),
    DISTANCE(R.string.site_sort_distance),
    MAP_CENTER(R.string.site_sort_map_center),
    USER_LOCATION(R.string.site_sort_user_location);

    @StringRes final int label;

    SiteListSort(@StringRes int label) {
        this.label = label;
    }

    @Nullable Origin origin(Origin mapCenter, @Nullable Origin userLocation) {
        return switch (this) {
            case ACCURACY -> null;
            case DISTANCE -> userLocation == null ? mapCenter : userLocation;
            case MAP_CENTER -> mapCenter;
            case USER_LOCATION -> userLocation;
        };
    }

    static List<Site> ordered(List<Site> sites, String query, @Nullable Origin origin) {
        List<Site> ordered = new ArrayList<>(sites);
        if (origin != null) {
            ordered.sort(Comparator.comparingDouble(origin::distanceTo).thenComparing(site -> site.name));
        } else {
            String needle = normalize(query);
            ordered.sort(Comparator.<Site>comparingInt(site -> relevance(normalize(site.name), needle))
                    .thenComparing(site -> site.name));
        }
        return ordered;
    }

    static String normalize(String name) {
        return Normalizer.normalize(name.trim(), Normalizer.Form.NFC).toLowerCase(Locale.ROOT);
    }

    private static int relevance(String name, String query) {
        if (name.equals(query)) return 0;
        if (name.startsWith(query)) return 1;
        if (name.contains(query)) return 2;
        return 3;
    }

    record Origin(double latitude, double longitude) {
        double distanceTo(Site site) {
            SiteVisitLocation point = SiteVisitLocation.resolve(site);
            return MapNearbyFilter.distanceMeters(latitude, longitude, point.lat, point.lng);
        }
    }
}
