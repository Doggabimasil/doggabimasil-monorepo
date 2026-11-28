package kr.doggabi.masil.map;

import android.content.Context;
import android.location.Location;
import android.os.SystemClock;
import android.view.View;
import android.widget.LinearLayout;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.naver.maps.geometry.LatLng;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;

import kr.doggabi.masil.R;
import kr.doggabi.masil.databinding.ItemRouteDetailBinding;
import kr.doggabi.masil.databinding.ViewRouteGuidanceBinding;

final class RouteGuidancePanel {
    private final ViewRouteGuidanceBinding panel;
    private final View content;
    private final Context context;
    private final RouteDetailsSheet routeDetails;
    private final IntConsumer onPeekHeightChanged;
    private final BottomSheetBehavior<LinearLayout> behavior;
    private final GuidanceProgress progress = new GuidanceProgress();
    private List<GuidanceProgress.Stage> stages = List.of();
    private List<ItemRouteDetailBinding> rows = List.of();
    private LatLng originPoint;
    private int totalSeconds;

    RouteGuidancePanel(ViewRouteGuidanceBinding panel, View content, RouteDetailsSheet routeDetails,
                       IntConsumer onPeekHeightChanged) {
        this.panel = panel;
        this.content = content;
        this.context = panel.getRoot().getContext();
        this.routeDetails = routeDetails;
        this.onPeekHeightChanged = onPeekHeightChanged;
        behavior = BottomSheetBehavior.from(panel.guideSheet);
        behavior.setGestureInsetBottomIgnored(true);
        panel.guideHandle.setOnClickListener(v -> behavior.setState(
                behavior.getState() == BottomSheetBehavior.STATE_EXPANDED
                        ? BottomSheetBehavior.STATE_COLLAPSED : BottomSheetBehavior.STATE_EXPANDED));
        panel.guideHandle.addOnLayoutChangeListener((v, l, t, r, b, oldL, oldT, oldR, oldB) -> {
            if (b - t != oldB - oldT && panel.getRoot().getVisibility() == View.VISIBLE) updateGuidePeekHeight();
        });
        behavior.addBottomSheetCallback(new BottomSheetBehavior.BottomSheetCallback() {
            @Override public void onStateChanged(View sheet, int state) {
                boolean expanded = state == BottomSheetBehavior.STATE_EXPANDED;
                if (expanded || state == BottomSheetBehavior.STATE_HALF_EXPANDED || state == BottomSheetBehavior.STATE_COLLAPSED) {
                    describeGuideHandle(expanded);
                    updateGuidePeekHeight();
                    boolean visible = state != BottomSheetBehavior.STATE_COLLAPSED;
                    panel.guideScroll.setAlpha(visible ? 1f : 0f);
                    panel.guideScroll.setImportantForAccessibility(visible
                            ? View.IMPORTANT_FOR_ACCESSIBILITY_AUTO : View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
                }
            }

            @Override public void onSlide(View sheet, float offset) {
                panel.guideScroll.setAlpha(Math.max(0f, Math.min(1f, offset * 4)));
            }
        });
    }

    private void updateGuidePeekHeight() {
        int inset = content.getPaddingBottom();
        if (panel.guideScroll.getPaddingBottom() != inset) panel.guideScroll.setPadding(0, 0, 0, inset);
        int peek = Math.max(dp(96), panel.guideHandle.getHeight()) + inset;
        behavior.setPeekHeight(peek);
        onPeekHeightChanged.accept(behavior.getState() == BottomSheetBehavior.STATE_HALF_EXPANDED
                ? Math.round(content.getHeight() * .43f) : peek);
    }

    private void describeGuideHandle(boolean expanded) {
        panel.guideHandle.setContentDescription(context.getString(R.string.directions_guidance_handle,
                context.getString(expanded ? R.string.directions_guidance_collapse : R.string.directions_guidance_expand),
                panel.guideTime.getText(), panel.guideMeta.getText()));
    }

    void show(CharSequence time, CharSequence meta, int maxHeight, boolean showSteps) {
        panel.guideTime.setText(time);
        panel.guideMeta.setText(meta);
        panel.getRoot().setVisibility(View.VISIBLE);
        panel.guideScroll.scrollTo(0, 0);
        panel.guideScroll.setAlpha(0f);
        panel.guideScroll.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        behavior.setMaxHeight(maxHeight);
        behavior.setState(BottomSheetBehavior.STATE_COLLAPSED);
        behavior.setFitToContents(!showSteps);
        if (showSteps) {
            behavior.setHalfExpandedRatio(.43f);
            behavior.setExpandedOffset(Math.max(0, content.getHeight() - maxHeight));
            panel.guideSheet.post(() -> {
                if (panel.getRoot().getVisibility() == View.VISIBLE)
                    behavior.setState(BottomSheetBehavior.STATE_HALF_EXPANDED);
            });
        }
        describeGuideHandle(false);
        updateGuidePeekHeight();
    }

    void hide() {
        panel.getRoot().setVisibility(View.GONE);
        progress.reset(-1);
        stages = List.of();
        rows = List.of();
        originPoint = null;
    }

    void updateRoute(List<DirectionsApi.Step> steps, boolean numberSteps, CharSequence origin,
                     CharSequence destination, LatLng originPoint, Location fix, int totalSeconds) {
        this.totalSeconds = totalSeconds;
        this.originPoint = originPoint;
        int previous = progress.current();
        GuidanceProgress.Stage previousStage = previous < 0 ? null : stages.get(previous);
        stages = makeStages(steps, numberSteps, destination);
        List<RouteDetailsSheet.Segment> segments = new ArrayList<>();
        int restored = -1;
        for (GuidanceProgress.Stage stage : stages) {
            if (previousStage != null && stage.steps().contains(previousStage.steps().get(0))) {
                restored = segments.size();
            }
            segments.add(stage.details());
        }
        progress.reset(restored);
        rows = routeDetails.populateTimeline(panel.guideTimeline, origin, destination, segments, numberSteps);
        if (restored >= 0) routeDetails.setCurrent(rows.get(restored), true);
        onPositionChanged(fix);
    }

    private List<GuidanceProgress.Stage> makeStages(List<DirectionsApi.Step> steps, boolean numberSteps, CharSequence destination) {
        List<GuidanceProgress.Stage> stages = new ArrayList<>();
        int index = 0;
        while (index < steps.size()) {
            DirectionsApi.Step step = steps.get(index);
            if (!numberSteps && "WALKING".equals(step.type())) {
                int start = index;
                int seconds = 0;
                boolean missingDuration = false;
                do {
                    int duration = steps.get(index++).durationSeconds();
                    if (duration < 0) missingDuration = true;
                    else seconds += duration;
                } while (index < steps.size() && "WALKING".equals(steps.get(index).type()));
                RouteDetailsSheet.Segment details = new RouteDetailsSheet.Segment("WALKING",
                        walkingDestination(steps, index, destination), missingDuration ? -1 : seconds, -1, List.of());
                stages.add(new GuidanceProgress.Stage(details, steps.subList(start, index)));
            } else {
                RouteDetailsSheet.Segment details = new RouteDetailsSheet.Segment(step.type(),
                        step.guidance(), step.durationSeconds(), step.stopCount(), step.stopNames(),
                        numberSteps ? android.graphics.Color.TRANSPARENT : RouteGuidanceMarkers.color(context, step),
                        "BUS".equals(step.type()) ? TransitVehicleBadges.forBus(context, step) : List.of());
                stages.add(new GuidanceProgress.Stage(details, List.of(step)));
                index++;
            }
        }
        return stages;
    }

    private String walkingDestination(List<DirectionsApi.Step> steps, int nextIndex, CharSequence destination) {
        if (nextIndex == steps.size()) return context.getString(R.string.directions_guidance_walk_to, destination);
        RouteDetailsSheet.Ride nextRide = RouteDetailsSheet.readRide(steps.get(nextIndex).guidance());
        return nextRide == null ? context.getString(R.string.directions_guidance_walk_transfer)
                : context.getString(R.string.directions_guidance_walk_to, nextRide.boarding());
    }

    int currentStage() {
        return progress.current();
    }

    void onPositionChanged(Location fix) {
        if (fix == null || !fix.hasAccuracy()
                || SystemClock.elapsedRealtimeNanos() - fix.getElapsedRealtimeNanos() > 30_000_000_000L) return;
        int previous = progress.current();
        int current = progress.update(stages, originPoint, new LatLng(fix.getLatitude(), fix.getLongitude()),
                fix.getAccuracy(), fix.getElapsedRealtimeNanos());
        int remaining = progress.remainingSeconds(stages, totalSeconds);
        String time = remaining == 0 ? RouteDuration.fromMinutes(context, 0) : RouteDuration.fromSeconds(context, remaining);
        if (!time.contentEquals(panel.guideTime.getText())) {
            panel.guideTime.setText(time);
            describeGuideHandle(behavior.getState() == BottomSheetBehavior.STATE_EXPANDED);
        }
        if (current == previous) return;
        if (previous >= 0) routeDetails.setCurrent(rows.get(previous), false);
        routeDetails.setCurrent(rows.get(current), true);
    }

    private int dp(int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}
