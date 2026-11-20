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
    DISTANCE(R.string.site_sort_distance);

    @StringRes final int label;

    SiteListSort(@StringRes int label) {
        this.label = label;
    }

    enum Center {
        MAP(R.string.site_sort_map_center),
        USER(R.string.site_sort_user_location);

        @StringRes final int label;

        Center(@StringRes int label) {
            this.label = label;
        }

        @Nullable Origin origin(Origin mapCenter, @Nullable Origin userLocation) {
            return this == MAP ? mapCenter : userLocation;
        }
    }

    List<Site> ordered(List<Site> sites, String query, @Nullable Origin origin) {
        List<Site> ordered = new ArrayList<>(sites);
        if (this == DISTANCE && origin != null) {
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
