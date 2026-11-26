package kr.doggabi.masil.map;

import android.content.Context;

import kr.doggabi.masil.R;

final class RouteDuration {
    private RouteDuration() { }

    static String fromSeconds(Context context, int seconds) {
        return fromMinutes(context, Math.max(1, Math.round(seconds / 60f)));
    }

    static String fromMinutes(Context context, int minutes) {
        if (minutes < 60) return context.getString(R.string.directions_duration_minutes, minutes);
        int hours = minutes / 60;
        int remainder = minutes % 60;
        return remainder == 0 ? context.getString(R.string.directions_duration_hours, hours)
                : context.getString(R.string.directions_duration_hours_minutes, hours, remainder);
    }
}
