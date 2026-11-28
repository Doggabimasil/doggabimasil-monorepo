package kr.doggabi.masil.map;

import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.Color;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.ColorUtils;
import androidx.core.view.ViewCompat;

import com.google.android.material.bottomsheet.BottomSheetBehavior;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import kr.doggabi.masil.R;
import kr.doggabi.masil.ui.SheetDialog;
import kr.doggabi.masil.databinding.ItemRouteDetailBinding;
import kr.doggabi.masil.databinding.SheetRouteDetailsBinding;

final class RouteDetailsSheet {
    record Segment(String type, String guidance, int durationSeconds, int stopCount, List<String> stopNames,
                   int lineColor, List<TransitVehicleBadges.Badge> busBadges) {
        Segment(String type, String guidance, int durationSeconds, int stopCount, List<String> stopNames) {
            this(type, guidance, durationSeconds, stopCount, stopNames, Color.TRANSPARENT, List.of());
        }
    }

    record Ride(String line, String boarding, String alighting) { }

    private record Marker(int label, int icon, int color) { }

    private static final Pattern TRANSIT_STOPS = Pattern.compile("^(.+?)\\s*\\(([^()]+?)\\s*[>→]\\s*([^()]+?)\\)$");
    private static final Marker ORIGIN = new Marker(R.string.directions_origin, R.drawable.route_origin_pin, R.color.accent_dokkaebi);
    private static final Marker DESTINATION = new Marker(R.string.directions_destination, R.drawable.route_destination_pin, R.color.text_primary);

    private final AppCompatActivity activity;
    private final LayoutInflater inflater;

    RouteDetailsSheet(AppCompatActivity activity) {
        this.activity = activity;
        inflater = activity.getLayoutInflater();
    }

    void show(CharSequence title, CharSequence time, CharSequence meta, CharSequence origin, CharSequence destination,
              List<Segment> segments, boolean numberSteps, boolean example, int maxHeight) {
        SheetRouteDetailsBinding binding = SheetRouteDetailsBinding.inflate(inflater);
        binding.routeDetailMode.setText(title);
        binding.routeDetailTime.setText(time);
        binding.routeDetailMeta.setText(meta);
        binding.routeDetailExample.setVisibility(example ? View.VISIBLE : View.GONE);

        populateTimeline(binding.routeDetailTimeline, origin, destination, segments, numberSteps);

        SheetDialog dialog = new SheetDialog(activity);
        dialog.setContentView(binding.getRoot());
        binding.routeDetailClose.setOnClickListener(v -> dialog.dismiss());
        if (maxHeight > 0) dialog.getBehavior().setMaxHeight(maxHeight);
        dialog.getBehavior().setSkipCollapsed(true);
        dialog.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
        dialog.show();
    }

    List<ItemRouteDetailBinding> populateTimeline(ViewGroup timeline, CharSequence origin, CharSequence destination,
                                                    List<Segment> segments, boolean numberSteps) {
        timeline.removeAllViews();
        List<ItemRouteDetailBinding> rows = new ArrayList<>();
        ItemRouteDetailBinding departure = row(timeline, ORIGIN, origin);
        ViewGroup.MarginLayoutParams startLine = (ViewGroup.MarginLayoutParams) departure.routeDetailLine.getLayoutParams();
        startLine.topMargin = dp(24);
        departure.routeDetailLine.setLayoutParams(startLine);

        int number = 0;
        for (Segment segment : segments) {
            String guidance = segment.guidance().trim();
            if (guidance.isEmpty()) guidance = activity.getString(marker(segment.type()).label());

            Marker marker = marker(segment.type());
            ItemRouteDetailBinding item = row(timeline, marker, guidance);
            rows.add(item);
            if (segment.lineColor() != Color.TRANSPARENT) {
                item.routeDetailLine.setBackgroundColor(segment.lineColor());
                item.routeDetailMarker.getBackground().setTint(segment.lineColor());
            }
            if (numberSteps) {
                item.routeDetailIcon.setVisibility(View.GONE);
                item.routeDetailNumber.setVisibility(View.VISIBLE);
                item.routeDetailNumber.setText(activity.getString(R.string.directions_detail_number, ++number));
                item.routeDetailHeading.setVisibility(View.GONE);
                item.routeDetailInstruction.setContentDescription(activity.getString(
                        R.string.directions_detail_numbered_instruction, number, guidance));
            } else if ("BUS".equals(segment.type()) || "SUBWAY".equals(segment.type())) {
                Ride ride = readRide(guidance);
                List<String> stops = segment.stopNames();
                if (!segment.busBadges().isEmpty()) {
                    item.routeDetailInstruction.setVisibility(View.GONE);
                    item.routeDetailBusBadges.setVisibility(View.VISIBLE);
                    for (var badge : segment.busBadges()) TransitVehicleBadges.add(item.routeDetailBusBadges, badge, false);
                } else if (ride != null) {
                    item.routeDetailInstruction.setText(ride.line());
                }
                if (ride != null || stops.size() >= 2) {
                    String boarding = ride != null ? ride.boarding() : stops.get(0);
                    String alighting = ride != null ? ride.alighting() : stops.get(stops.size() - 1);
                    item.routeDetailBoarding.setText(activity.getString(R.string.directions_detail_boarding, boarding));
                    item.routeDetailAlighting.setText(activity.getString(R.string.directions_detail_alighting, alighting));
                    item.routeDetailBoarding.setVisibility(View.VISIBLE);
                    item.routeDetailAlighting.setVisibility(View.VISIBLE);
                    bindPassedStops(item, stops, segment.lineColor());
                }
            }
            if (!numberSteps) bindMetrics(item, segment);
        }

        ItemRouteDetailBinding arrival = row(timeline, DESTINATION, destination);
        ViewGroup.LayoutParams endLine = arrival.routeDetailLine.getLayoutParams();
        endLine.height = dp(24);
        arrival.routeDetailLine.setLayoutParams(endLine);
        return rows;
    }

    private void bindPassedStops(ItemRouteDetailBinding item, List<String> stops, int color) {
        int lineColor = color == Color.TRANSPARENT ? activity.getColor(R.color.border_default) : color;
        List<View> dots = new ArrayList<>();
        for (int i = 1; i < stops.size() - 1; i++) {
            String name = stops.get(i).trim();
            if (name.isEmpty()) continue;
            TextView label = new TextView(activity);
            label.setText(name);
            label.setTextSize(13);
            label.setTextColor(activity.getColor(R.color.text_muted));
            label.setPadding(0, dp(7), 0, dp(7));
            label.setLineSpacing(dp(4), 1f);
            item.routeDetailPassedStops.addView(label, new LinearLayout.LayoutParams(-1, -2));

            // 정류장 점은 왼쪽 노선 선 위에 그린다. 별도의 선을 만들지 않는다.
            View dot = new View(activity);
            GradientDrawable dotShape = new GradientDrawable();
            dotShape.setShape(GradientDrawable.OVAL);
            int surface = activity.getColor(R.color.bg_field);
            dotShape.setColor(ColorUtils.blendARGB(Color.WHITE, surface, .25f));
            dotShape.setStroke(dp(1), ColorUtils.blendARGB(lineColor, surface, .25f));
            dot.setBackground(dotShape);
            dot.setVisibility(View.GONE);
            item.routeDetailLane.addView(dot, new FrameLayout.LayoutParams(dp(8), dp(8),
                    Gravity.TOP | Gravity.CENTER_HORIZONTAL));
            dots.add(dot);
        }
        if (dots.isEmpty()) return;
        item.getRoot().addOnLayoutChangeListener((v, l, t, r, b, oldL, oldT, oldR, oldB) -> placeStopDots(item, dots));
        item.routeDetailToggleStops.setVisibility(View.VISIBLE);
        item.routeDetailToggleStops.setOnClickListener(v -> {
            boolean expand = item.routeDetailPassedStops.getVisibility() != View.VISIBLE;
            item.routeDetailPassedStops.setVisibility(expand ? View.VISIBLE : View.GONE);
            for (View dot : dots) dot.setVisibility(expand ? View.VISIBLE : View.GONE);
            item.routeDetailToggleStops.setText(expand
                    ? R.string.directions_detail_hide_stops : R.string.directions_detail_show_stops);
        });
    }

    /** 펼친 정류장 이름 높이에 맞춰 왼쪽 선 위의 점 위치를 옮긴다. translation만 바꾸므로 레이아웃을 다시 요청하지 않는다. */
    private void placeStopDots(ItemRouteDetailBinding item, List<View> dots) {
        ViewGroup root = item.getRoot();
        android.graphics.Rect lane = new android.graphics.Rect();
        item.routeDetailLane.getDrawingRect(lane);
        root.offsetDescendantRectToMyCoords(item.routeDetailLane, lane);
        android.graphics.Rect stop = new android.graphics.Rect();
        for (int i = 0; i < dots.size() && i < item.routeDetailPassedStops.getChildCount(); i++) {
            View label = item.routeDetailPassedStops.getChildAt(i);
            label.getDrawingRect(stop);
            root.offsetDescendantRectToMyCoords(label, stop);
            View dot = dots.get(i);
            dot.setTranslationY(stop.centerY() - lane.top - dot.getLayoutParams().height / 2f);
        }
    }

    static Ride readRide(String guidance) {
        var match = TRANSIT_STOPS.matcher(guidance.trim());
        return match.matches() ? new Ride(match.group(1).trim(), match.group(2).trim(), match.group(3).trim()) : null;
    }

    void setCurrent(ItemRouteDetailBinding item, boolean current) {
        GradientDrawable ring = null;
        if (current) {
            ring = new GradientDrawable();
            ring.setShape(GradientDrawable.OVAL);
            ring.setColor(android.graphics.Color.TRANSPARENT);
            ring.setStroke(dp(2), activity.getColor(R.color.text_primary));
        }
        item.routeDetailMarker.setForeground(ring);
        item.routeDetailMarker.setScaleX(current ? 1.12f : 1f);
        item.routeDetailMarker.setScaleY(current ? 1.12f : 1f);
        item.getRoot().setSelected(current);
        item.routeDetailInstruction.setSelected(current);
        ViewCompat.setStateDescription(item.routeDetailInstruction,
                current ? activity.getString(R.string.directions_guidance_current_step) : null);
    }

    private void bindMetrics(ItemRouteDetailBinding item, Segment segment) {
        String duration = segment.durationSeconds() < 0 ? "" : RouteDuration.fromSeconds(activity, segment.durationSeconds());
        boolean ridesTransit = "BUS".equals(segment.type()) || "SUBWAY".equals(segment.type());
        String stops = !ridesTransit || segment.stopCount() < 0 ? ""
                : activity.getString(R.string.directions_detail_stop_count, segment.stopCount());
        if (duration.isEmpty() && stops.isEmpty()) return;
        item.routeDetailMetrics.setText(duration.isEmpty() ? stops : stops.isEmpty() ? duration
                : activity.getString(R.string.directions_detail_duration_stops, duration, stops));
        item.routeDetailMetrics.setVisibility(View.VISIBLE);
    }

    private ItemRouteDetailBinding row(ViewGroup parent, Marker marker, CharSequence text) {
        ItemRouteDetailBinding item = ItemRouteDetailBinding.inflate(inflater, parent, false);
        int color = activity.getColor(marker.color());
        GradientDrawable disk = new GradientDrawable();
        disk.setShape(GradientDrawable.OVAL);
        disk.setColor(color);
        item.routeDetailMarker.setBackground(disk);
        item.routeDetailIcon.setImageResource(marker.icon());
        item.routeDetailIcon.setImageTintList(ColorStateList.valueOf(activity.getColor(R.color.bg_base)));
        item.routeDetailLabel.setText(marker.label());
        item.routeDetailLabel.setTextColor(color);
        item.routeDetailInstruction.setText(text);
        parent.addView(item.getRoot());
        return item;
    }

    private static Marker marker(String type) {
        return switch (type) {
            case "BUS" -> new Marker(R.string.directions_bus, R.drawable.route_icon_bus, R.color.directions_line_bus);
            case "SUBWAY" -> new Marker(R.string.directions_subway, R.drawable.ic_route_subway, R.color.directions_line_subway);
            case "DRIVING" -> new Marker(R.string.directions_drive, R.drawable.route_icon_car, R.color.accent_dokkaebi);
            case "WALKING" -> new Marker(R.string.directions_walk, R.drawable.route_icon_walk, R.color.accent_dokkaebi);
            default -> new Marker(R.string.directions_transit, R.drawable.route_icon_bus, R.color.accent_dokkaebi);
        };
    }

    private int dp(int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }
}
