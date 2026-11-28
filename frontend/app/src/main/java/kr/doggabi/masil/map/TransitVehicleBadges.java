package kr.doggabi.masil.map;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.appcompat.content.res.AppCompatResources;
import androidx.core.graphics.ColorUtils;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import kr.doggabi.masil.R;

final class TransitVehicleBadges {
    private static final Pattern BUS_PREFIX = Pattern.compile(
            "^(?:간선|지선|마을|광역|직행좌석|직행|순환|일반|좌석|급행|심야)\\s+");
    private static final Pattern BUS_MORE = Pattern.compile("\\s+외\\s*\\d+\\s*대\\s*$");
    private static final Pattern BUS_NUMBER = Pattern.compile("[\\p{L}]*\\d+[\\p{L}\\d-]*");

    private TransitVehicleBadges() { }

    record Badge(String name, int color) { }

    static List<Badge> forBus(Context context, DirectionsApi.Step step) {
        List<DirectionsApi.Vehicle> vehicles = step.vehicles();
        if (vehicles.isEmpty()) {
            String name = step.vehicleName();
            if (name.isBlank()) {
                RouteDetailsSheet.Ride ride = RouteDetailsSheet.readRide(step.guidance());
                name = ride == null ? step.guidance().trim() : ride.line();
                if (!BUS_NUMBER.matcher(busNumber(name)).matches()) return List.of();
            }
            vehicles = List.of(new DirectionsApi.Vehicle(name, step.vehicleType()));
        }
        Map<String, Badge> badges = new LinkedHashMap<>();
        for (DirectionsApi.Vehicle vehicle : vehicles) {
            String number = busNumber(vehicle.name());
            if (!number.isEmpty()) badges.putIfAbsent(number, new Badge(number,
                    RouteGuidanceMarkers.busColor(context, vehicle.type(), vehicle.name())));
        }
        return List.copyOf(badges.values());
    }

    private static String busNumber(String name) {
        String withoutCount = BUS_MORE.matcher(name.trim()).replaceFirst("");
        return BUS_PREFIX.matcher(withoutCount).replaceFirst("").trim();
    }

    static TextView add(ViewGroup group, Badge badge, boolean subway) {
        Context context = group.getContext();
        float density = context.getResources().getDisplayMetrics().density;
        TextView view = new TextView(context);
        view.setText(badge.name());
        view.setTextSize(13);
        view.setTypeface(view.getTypeface(), Typeface.BOLD);
        int foreground = ColorUtils.calculateContrast(Color.WHITE, badge.color()) >= 4.5
                ? Color.WHITE : Color.BLACK;
        view.setTextColor(foreground);
        sizeForRow(view);
        GradientDrawable background = new GradientDrawable();
        background.setColor(badge.color());
        background.setCornerRadius(13 * density);
        view.setBackground(background);
        int padX = Math.round(8 * density);
        view.setPaddingRelative(padX, 0, Math.round(10 * density), 0);
        var icon = AppCompatResources.getDrawable(context,
                subway ? R.drawable.ic_route_subway : R.drawable.route_icon_bus).mutate();
        icon.setTint(foreground);
        int iconSize = Math.round(14 * density);
        icon.setBounds(0, 0, iconSize, iconSize);
        view.setCompoundDrawablesRelative(icon, null, null, null);
        view.setCompoundDrawablePadding(Math.round(4 * density));
        group.addView(view);
        return view;
    }

    static void sizeForRow(TextView view) {
        // Equal row heights keep Hangul route names from clipping next to numeric badges.
        var metrics = view.getResources().getDisplayMetrics();
        float scaledHeight = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 22, metrics);
        view.setMinHeight(Math.round(Math.max(26 * metrics.density, scaledHeight)));
        view.setIncludeFontPadding(false);
        view.setGravity(Gravity.CENTER_VERTICAL);
    }
}
