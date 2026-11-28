package kr.doggabi.masil.map;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PointF;
import android.graphics.drawable.Drawable;
import android.location.Location;

import androidx.appcompat.content.res.AppCompatResources;
import androidx.core.graphics.ColorUtils;

import com.naver.maps.geometry.LatLng;
import com.naver.maps.map.NaverMap;
import com.naver.maps.map.overlay.Marker;
import com.naver.maps.map.overlay.OverlayImage;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import kr.doggabi.masil.R;

final class RouteGuidanceMarkers {
    private static final Pattern NUMBERED_LINE = Pattern.compile("(?:^|[^0-9])([1-9])\\s*호선");
    // RGB values from the Seoul Metropolitan Government subway color guide.
    private static final int[] SEOUL_LINES = {
            0xFF004A85, 0xFF00A23F, 0xFFED6C00, 0xFF009BCE, 0xFF794698,
            0xFF7C4932, 0xFF6E7E31, 0xFFD11D70, 0xFFA49D87
    };
    private static final Map<String, Integer> NAMED_LINES = Map.ofEntries(
            Map.entry("우이신설", 0xFFBACC50), Map.entry("신림", 0xFF5E7DBB),
            Map.entry("신분당", 0xFFB81B30), Map.entry("수인분당", 0xFFECA300),
            Map.entry("공항철도", 0xFF0079AC), Map.entry("경의중앙", 0xFF6AC2B3),
            Map.entry("경춘", 0xFF007A62), Map.entry("서해", 0xFF5EAC41),
            Map.entry("김포골드", 0xFF957326), Map.entry("경강", 0xFF0B318F),
            Map.entry("GTX-A", 0xFF9A6292), Map.entry("인천1", 0xFFB4C7E7),
            Map.entry("인천2", 0xFFF4A462), Map.entry("의정부", 0xFFF0831E),
            Map.entry("에버라인", 0xFF44A436));

    private final Map<Integer, OverlayImage> stopIcons = new java.util.HashMap<>();
    private final Context context;
    private final List<Marker> markers = new ArrayList<>();
    private final Map<DrivingManeuver, Bitmap> maneuverIcons = new EnumMap<>(DrivingManeuver.class);
    private final Map<DrivingManeuver, OverlayImage> mapManeuverIcons = new EnumMap<>(DrivingManeuver.class);
    private Marker drivingPosition;

    RouteGuidanceMarkers(Context context) {
        this.context = context;
    }

    void clear() {
        for (Marker marker : markers) marker.setMap(null);
        markers.clear();
    }

    static int color(Context context, DirectionsApi.Step step) {
        String line = displayLine(step);
        return switch (step.type()) {
            case "BUS" -> busColor(context, step.vehicleType(), line);
            case "SUBWAY" -> {
                String compact = line.replaceAll("[\\s·・.-]+", "");
                Integer namedColor = null;
                for (var entry : NAMED_LINES.entrySet()) {
                    if (compact.contains(entry.getKey())) {
                        namedColor = entry.getValue();
                        break;
                    }
                }
                if (namedColor != null) yield namedColor;
                var number = NUMBERED_LINE.matcher(line);
                yield number.find() ? SEOUL_LINES[Integer.parseInt(number.group(1)) - 1]
                        : context.getColor(R.color.directions_line_subway);
            }
            default -> context.getColor(R.color.accent_dokkaebi);
        };
    }

    static int busColor(Context context, String type, String line) {
        String category = type.isBlank() ? line.strip().split("\\s+", 2)[0] : type.strip();
        return switch (category) {
            case "간선" -> context.getColor(R.color.directions_bus_trunk);
            case "지선", "마을" -> context.getColor(R.color.directions_bus_branch);
            case "광역", "직행", "직행좌석" -> context.getColor(R.color.directions_bus_express);
            case "순환" -> context.getColor(R.color.directions_bus_circular);
            default -> context.getColor(R.color.directions_line_bus);
        };
    }

    void show(NaverMap map, DirectionsApi.Route route, List<DirectionsApi.Step> steps) {
        if ("WALKING".equals(route.type())) {
            drawWalkingTurns(map, steps);
            return;
        }

        if ("DRIVING".equals(route.type())) {
            drawDrivingTurns(map, steps);
            return;
        }

        boolean boarded = false;
        for (DirectionsApi.Step step : steps) {
            boolean subway = "SUBWAY".equals(step.type());
            if (!subway && !"BUS".equals(step.type())) continue;
            List<LatLng> points = step.points();
            if (!points.isEmpty()) {
                int color = color(context, step);
                for (LatLng position : step.intermediateStops()) {
                    Marker marker = placeMarker(map, position, stopIcons.computeIfAbsent(color, this::stopIcon), 7);
                    marker.setGlobalZIndex(1001);
                }
                int icon = subway ? R.drawable.ic_route_subway : R.drawable.route_icon_bus;
                int label = boarded ? R.string.directions_guidance_transfer
                        : subway ? R.string.directions_guidance_board_subway : R.string.directions_guidance_board_bus;
                Marker boarding = addTransportMarker(map, points.get(0), icon, label, color, boarded);
                boarding.setZIndex(1);
                if (points.size() > 1 && !points.get(0).equals(points.get(points.size() - 1))) {
                    addTransportMarker(map, points.get(points.size() - 1), R.drawable.route_icon_walk,
                            R.string.directions_guidance_alight, color, false);
                }
            }
            boarded = true;
        }
    }

    void showDrivingPosition(NaverMap map, LatLng position, Float direction) {
        if (drivingPosition == null) {
            drivingPosition = new Marker();
            drivingPosition.setIcon(OverlayImage.fromResource(R.drawable.ic_driving_location));
            drivingPosition.setWidth(dp(44));
            drivingPosition.setHeight(dp(44));
            drivingPosition.setAnchor(new PointF(.5f, .5f));
            drivingPosition.setFlat(true);
            drivingPosition.setGlobalZIndex(1003);
        }
        drivingPosition.setPosition(position);
        if (direction != null) drivingPosition.setAngle(direction);
        if (drivingPosition.getMap() != map) drivingPosition.setMap(map);
    }

    void hideDrivingPosition() {
        if (drivingPosition == null) return;
        drivingPosition.setMap(null);
        drivingPosition = null;
    }

    private void drawDrivingTurns(NaverMap map, List<DirectionsApi.Step> steps) {
        for (DirectionsApi.Step step : steps) {
            DrivingManeuver maneuver = DrivingManeuver.from(step);
            List<LatLng> points = step.points();
            if (maneuver == DrivingManeuver.UNKNOWN || maneuver == DrivingManeuver.ARRIVAL || points.size() < 2) continue;

            LatLng turn = points.get(points.size() - 1);
            int previous = points.size() - 2;
            while (previous > 0 && distance(points.get(previous), turn) < 8) previous--;
            LatLng approach = points.get(previous);
            if (distance(approach, turn) < 1) continue;
            Marker marker = placeMarker(map, turn, mapManeuverIcon(maneuver), 46);
            marker.setFlat(true);
            marker.setAngle((bearing(approach, turn) + 360) % 360);
            marker.setMinZoom(14);
        }
    }

    private OverlayImage stopIcon(int color) {
        Bitmap image = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(image);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(ColorUtils.setAlphaComponent(color, 196));
        canvas.drawCircle(16, 16, 15, paint);
        paint.setColor(0xC4FFFFFF);
        canvas.drawCircle(16, 16, 8, paint);
        return OverlayImage.fromBitmap(image);
    }

    Bitmap maneuverIcon(DrivingManeuver maneuver) {
        return maneuverIcons.computeIfAbsent(maneuver, this::drawManeuverIcon);
    }

    private OverlayImage mapManeuverIcon(DrivingManeuver maneuver) {
        return mapManeuverIcons.computeIfAbsent(maneuver, key -> OverlayImage.fromBitmap(maneuverIcon(key)));
    }

    private Marker addTransportMarker(NaverMap map, LatLng position, int icon, int label, int color, boolean transfer) {
        Marker marker = placeMarker(map, position, boardingIcon(icon, color, transfer), transfer ? 30 : 26);
        marker.setCaptionText(context.getString(label));
        marker.setCaptionTextSize(11);
        marker.setCaptionMinZoom(15);
        marker.setCaptionColor(context.getColor(R.color.text_primary));
        marker.setCaptionHaloColor(context.getColor(R.color.bg_base));
        return marker;
    }

    private static String displayLine(DirectionsApi.Step step) {
        if (!step.vehicleName().isBlank()) return step.vehicleName();
        int stops = step.guidance().indexOf('(');
        return (stops < 0 ? step.guidance() : step.guidance().substring(0, stops)).trim();
    }

    private void drawWalkingTurns(NaverMap map, List<DirectionsApi.Step> steps) {
        List<LatLng> connected = new ArrayList<>();
        for (DirectionsApi.Step step : steps) {
            List<LatLng> section = step.points();
            if (section.isEmpty()) continue;
            if (!connected.isEmpty() && distance(connected.get(connected.size() - 1), section.get(0)) > 14) {
                drawTurns(map, connected);
                connected.clear();
            }
            for (LatLng point : section) {
                if (connected.isEmpty() || distance(connected.get(connected.size() - 1), point) >= 0.8f) {
                    connected.add(point);
                }
            }
        }
        drawTurns(map, connected);
    }

    private void drawTurns(NaverMap map, List<LatLng> points) {
        LatLng lastTurn = null;
        for (int i = 1; i < points.size() - 1; i++) {
            LatLng point = points.get(i);
            if (lastTurn != null && distance(lastTurn, point) < 13) continue;
            int before = i - 1;
            int after = i + 1;
            while (before > 0 && distance(point, points.get(before)) < 7) before--;
            while (after < points.size() - 1 && distance(point, points.get(after)) < 7) after++;
            LatLng approach = points.get(before);
            LatLng departure = points.get(after);
            if (distance(approach, point) < 4 || distance(point, departure) < 4) continue;

            float incoming = bearing(approach, point);
            float outgoing = bearing(point, departure);
            float delta = (outgoing - incoming + 540) % 360 - 180;
            if (Math.abs(delta) < 42) continue;
            Marker arrow = placeMarker(map, point,
                    mapManeuverIcon(delta > 0 ? DrivingManeuver.RIGHT : DrivingManeuver.LEFT), 26);
            arrow.setFlat(true);
            arrow.setAngle((incoming + 360) % 360);
            lastTurn = point;
        }
    }

    private Marker placeMarker(NaverMap map, LatLng point, OverlayImage image, int size) {
        Marker marker = new Marker(point);
        marker.setIcon(image);
        marker.setWidth(dp(size));
        marker.setHeight(dp(size));
        marker.setAnchor(new PointF(.5f, .5f));
        marker.setGlobalZIndex(1002);
        marker.setMap(map);
        markers.add(marker);
        return marker;
    }

    private Bitmap drawManeuverIcon(DrivingManeuver maneuver) {
        Bitmap bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        if (maneuver == DrivingManeuver.LEFT) canvas.scale(-1, 1, 32, 32);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStyle(Paint.Style.STROKE);
        Path shape = new Path();
        switch (maneuver) {
            case LEFT, RIGHT -> {
                shape.moveTo(23, 52);
                shape.lineTo(23, 31);
                shape.quadTo(23, 21, 33, 21);
                shape.lineTo(51, 21);
                shape.moveTo(41, 11);
                shape.lineTo(51, 21);
                shape.lineTo(41, 31);
            }
            case U_TURN -> {
                shape.moveTo(47, 52);
                shape.lineTo(47, 26);
                shape.cubicTo(47, 8, 18, 8, 18, 26);
                shape.lineTo(18, 43);
                shape.moveTo(8, 33);
                shape.lineTo(18, 43);
                shape.lineTo(28, 33);
            }
            case STRAIGHT -> {
                shape.moveTo(32, 53);
                shape.lineTo(32, 12);
                shape.moveTo(18, 26);
                shape.lineTo(32, 12);
                shape.lineTo(46, 26);
            }
            case ROUNDABOUT -> {
                shape.moveTo(32, 55);
                shape.lineTo(32, 49);
                shape.arcTo(16, 17, 48, 49, 90, 180, false);
                shape.lineTo(32, 10);
                shape.moveTo(23, 19);
                shape.lineTo(32, 10);
                shape.lineTo(41, 19);
                shape.arcTo(16, 17, 48, 49, -48, 102, true);
            }
            case ARRIVAL -> {
                shape.moveTo(16, 54);
                shape.lineTo(16, 12);
                shape.lineTo(49, 12);
                shape.lineTo(41, 24);
                shape.lineTo(49, 35);
                shape.lineTo(16, 35);
            }
            case UNKNOWN -> { }
        }
        paint.setStrokeWidth(13);
        paint.setColor(context.getColor(R.color.bg_base));
        canvas.drawPath(shape, paint);
        paint.setStrokeWidth(7);
        paint.setColor(context.getColor(R.color.text_primary));
        canvas.drawPath(shape, paint);
        return bitmap;
    }

    private OverlayImage boardingIcon(int icon, int color, boolean transfer) {
        Bitmap bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(context.getColor(R.color.bg_base));
        canvas.drawCircle(32, 32, 31, paint);
        if (transfer) {
            paint.setColor(context.getColor(R.color.text_primary));
            canvas.drawCircle(32, 32, 28, paint);
            paint.setColor(context.getColor(R.color.bg_base));
            canvas.drawCircle(32, 32, 25, paint);
        }
        paint.setColor(color);
        canvas.drawCircle(32, 32, transfer ? 22 : 26, paint);
        Drawable glyph = AppCompatResources.getDrawable(context, icon);
        glyph.mutate().setTint(context.getColor(R.color.bg_base));
        glyph.setBounds(16, 16, 48, 48);
        glyph.draw(canvas);
        return OverlayImage.fromBitmap(bitmap);
    }

    private static float distance(LatLng a, LatLng b) {
        float[] result = new float[1];
        Location.distanceBetween(a.latitude, a.longitude, b.latitude, b.longitude, result);
        return result[0];
    }

    private static float bearing(LatLng a, LatLng b) {
        float[] result = new float[2];
        Location.distanceBetween(a.latitude, a.longitude, b.latitude, b.longitude, result);
        return result[1];
    }

    private int dp(int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}
