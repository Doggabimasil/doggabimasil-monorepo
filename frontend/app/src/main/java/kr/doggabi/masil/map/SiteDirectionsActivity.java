package kr.doggabi.masil.map;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.os.SystemClock;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.graphics.Color;
import android.graphics.PointF;
import android.view.View;
import android.view.Surface;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;
import androidx.lifecycle.Lifecycle;

import com.google.android.material.button.MaterialButton;
import com.naver.maps.geometry.LatLng;
import com.naver.maps.geometry.LatLngBounds;
import com.naver.maps.map.CameraUpdate;
import com.naver.maps.map.CameraPosition;
import com.naver.maps.map.MapFragment;
import com.naver.maps.map.NaverMap;
import com.naver.maps.map.NaverMapOptions;
import com.naver.maps.map.overlay.Marker;
import com.naver.maps.map.overlay.LocationOverlay;
import com.naver.maps.map.overlay.OverlayImage;
import com.naver.maps.map.overlay.PolylineOverlay;

import java.util.ArrayList;
import java.util.List;

import kr.doggabi.masil.R;
import kr.doggabi.masil.auth.AppLanguage;
import kr.doggabi.masil.databinding.ActivitySiteDirectionsBinding;
import kr.doggabi.masil.site.Site;
import kr.doggabi.masil.site.SiteNames;
import kr.doggabi.masil.location.MapLocationController;
import kr.doggabi.masil.location.MapLocationFix;
import okhttp3.Call;
import kr.doggabi.masil.ui.SystemInsets;

public final class SiteDirectionsActivity extends AppCompatActivity {
    private static final String MODE = "mode";
    private static final String PREVIEW = "preview";
    private static final String GUIDANCE = "guidance";

    static Intent intent(Context context, Site site) {
        SiteVisitLocation position = SiteVisitLocation.resolve(site);
        return new Intent(context, SiteDirectionsActivity.class)
                .putExtra("siteId", site.siteId)
                .putExtra("siteName", site.name)
                .putExtra("siteLatitude", position.lat)
                .putExtra("siteLongitude", position.lng);
    }

    private ActivitySiteDirectionsBinding binding;
    private DirectionsMode mode = DirectionsMode.WALK;
    private String walkingPreference = "FASTEST";
    private boolean choosingTransit;
    private boolean preview, mapReady, guiding, resumeGuidance;
    private int restoredRoute;
    private DirectionsMapLayout mapLayout;
    private RouteGuidancePanel guidancePanel;
    private RouteGuidanceMarkers guideMarkers;
    private RouteDetailsSheet routeDetails;
    private double lat, lng;
    private String siteId, siteName;
    private final DirectionsApi directions = new DirectionsApi();
    private final TransitWalkingConnections walkingConnections =
            new TransitWalkingConnections(directions, this::runOnUiThread);
    private LatLng routeOriginPoint;
    private MapLocationController location;
    private Call routeCall;
    private boolean findingLocation;
    private int requestVersion, routeMessage, selectedRoute;
    private List<DirectionsApi.Route> routes = List.of();
    private final List<PolylineOverlay> routeLines = new ArrayList<>();
    private NaverMap routeMap;
    private NaverMap.OnLoadListener routeMapLoaded;
    private DirectionsApi.AddressMatch selectedOrigin;
    private RouteOriginPicker originPicker;
    private Location currentFix;
    private final Runnable expireFix = () -> {
        currentFix = null;
        refreshMapOrigins();
    };
    private DeviceHeading deviceHeading;
    private LocationManager locationManager;
    private boolean followHeading, trackingCourse;
    private boolean followHeadingBeforeGuidance, guidanceCameraNeedsZoom;
    private DirectionsApi.Step shownDrivingStep;
    private Float deviceBearing, courseBearing;
    private Location courseAnchor;
    private long courseTimeNanos;
    private final LocationListener courseListener = fix -> {
        if (!trackingCourse || !(followHeading || guiding)) return;
        if (followHeading || isDrivingGuidance()) recordCourse(fix);
        updateCurrentFix(fix);
        updateFollowCamera();
    };
    private OverlayImage headingIcon;
    private Marker addressOriginMarker, destinationMarker;
    private NaverMap.OnCameraChangeListener cameraListener;
    private boolean recenterLocation, entryLookupStarted;
    private static final long FOLLOW_PAUSE_AFTER_GESTURE_MS = 6_000;
    private long lastMapGestureAt;
    private boolean followPausedByGesture;
    private final Runnable resumeFollowCamera = this::updateFollowCamera;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        SystemInsets.enableDarkEdgeToEdge(this);

        Intent intent = getIntent();
        siteId = intent.getStringExtra("siteId");
        siteName = SiteNames.site(this, siteId, intent.getStringExtra("siteName"));
        if (siteName.isEmpty()) {
            finish();
            return;
        }
        lat = intent.getDoubleExtra("siteLatitude", Double.NaN);
        lng = intent.getDoubleExtra("siteLongitude", Double.NaN);
        if (state != null) {
            mode = DirectionsMode.valueOf(state.getString(MODE, DirectionsMode.WALK.name()));
            preview = state.getBoolean(PREVIEW);
            resumeGuidance = state.getBoolean(GUIDANCE);
            restoredRoute = state.getInt("selectedRoute");
            String name = state.getString("originName");
            if (name != null) {
                selectedOrigin = new DirectionsApi.AddressMatch(name, "",
                        new LatLng(state.getDouble("originLatitude"), state.getDouble("originLongitude")));
            }
        }

        binding = ActivitySiteDirectionsBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        SystemInsets.applyToContent(this, binding.routeContent, null);
        mapLayout = new DirectionsMapLayout(binding);
        guideMarkers = new RouteGuidanceMarkers(this);
        routeDetails = new RouteDetailsSheet(this);
        originPicker = new RouteOriginPicker(this, binding, directions, this::setOrigin,
                () -> currentFix == null ? null : new LatLng(currentFix.getLatitude(), currentFix.getLongitude()),
                () -> { if (currentFix == null) location.requestAutomatically(); });
        guidancePanel = new RouteGuidancePanel(binding.routeGuidance, binding.routeContent, routeDetails,
                mapLayout::setGuidePeekHeight);
        deviceHeading = new DeviceHeading(this, () -> {
            android.view.Display display = binding.getRoot().getDisplay();
            return display == null ? Surface.ROTATION_0 : display.getRotation();
        }, this::renderHeading);
        locationManager = getSystemService(LocationManager.class);
        location = new MapLocationController(this, (fix, automatic) -> {
            if (fix != null && (currentFix == null
                    || fix.getElapsedRealtimeNanos() >= currentFix.getElapsedRealtimeNanos())) updateCurrentFix(fix);
            if (followHeading || guiding) startCourseUpdates();
            if (fix == null) return;
            LatLng point = new LatLng(fix.getLatitude(), fix.getLongitude());
            if (recenterLocation) {
                recenterLocation = false;
                moveMap(CameraUpdate.scrollTo(point));
            }
            if (findingLocation) loadRoute(point);
        }, loading -> binding.routeMyLocation.setEnabled(!loading));
        location.setOnUnavailableListener(() -> {
            recenterLocation = false;
            if (!findingLocation) return;
            findingLocation = false;
            routeMessage = R.string.directions_location_required;
            render();
        });

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (originPicker.editing()) {
                    originPicker.dismiss();
                } else if (guiding) {
                    endGuidance();
                } else if (mapLayout.isExpanded()) {
                    toggleMapPanels();
                } else if (!preview && mode == DirectionsMode.TRANSIT && !choosingTransit && !routes.isEmpty()) {
                    showAlternatives();
                } else if (preview) {
                    preview = false;
                    render();
                } else {
                    finish();
                }
            }
        });
        binding.routeBack.setOnClickListener(v -> getOnBackPressedDispatcher().onBackPressed());
        binding.routeWalk.setOnClickListener(v -> selectMode(DirectionsMode.WALK));
        binding.routeDrive.setOnClickListener(v -> selectMode(DirectionsMode.DRIVE));
        binding.routeTransit.setOnClickListener(v -> selectMode(DirectionsMode.TRANSIT));
        binding.originRow.setOnClickListener(v -> {
            if (!preview && directions.configured()) {
                originPicker.show();
            }
        });
        binding.routeZoomIn.setOnClickListener(v -> moveMap(CameraUpdate.zoomIn()));
        binding.routeZoomOut.setOnClickListener(v -> moveMap(CameraUpdate.zoomOut()));
        binding.routeNorth.setOnClickListener(v -> toggleFollowHeading());
        binding.routeMyLocation.setOnClickListener(v -> {
            recenterLocation = true;
            location.request();
        });
        binding.routePrimary.setOnClickListener(v -> {
            if (preview) showExampleDetails();
            else if (!routes.isEmpty()) startGuidance();
            else if (supportsLiveRoute()) requestRoute(true);
        });
        binding.routePreviewOpen.setOnClickListener(v -> {
            if (supportsLiveRoute() && !canShowDriveExample()) {
                if (mode == DirectionsMode.TRANSIT && !routes.isEmpty()) showAlternatives();
                else requestRoute(true);
            } else {
                preview = true;
                render();
            }
        });

        render();
        setupMap();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(MODE, mode.name());
        outState.putBoolean(PREVIEW, preview);
        outState.putBoolean(GUIDANCE, guiding || resumeGuidance);
        outState.putInt("selectedRoute", guiding ? selectedRoute : restoredRoute);
        if (selectedOrigin != null) {
            outState.putString("originName", selectedOrigin.address());
            outState.putDouble("originLatitude", selectedOrigin.position().latitude);
            outState.putDouble("originLongitude", selectedOrigin.position().longitude);
        }
    }

    private void setupMap() {
        if (getString(R.string.naver_map_key_id).trim().isEmpty()
                || !(Math.abs(lat) <= 90 && Math.abs(lng) <= 180)) return;

        binding.routeMapStatus.setText(R.string.map_loading_title);
        LatLng destination = new LatLng(lat, lng);
        MapFragment fragment = (MapFragment) getSupportFragmentManager()
                .findFragmentById(R.id.routeMapHost);
        if (fragment == null) {
            fragment = MapFragment.newInstance(new NaverMapOptions()
                    .locale(AppLanguage.current(this).speechLocale())
                    .nightModeEnabled(true)
                    .useTextureView(true)
                    .camera(new CameraPosition(destination, 15)));
            getSupportFragmentManager().beginTransaction()
                    .add(R.id.routeMapHost, fragment).commitNow();
        }
        fragment.getMapAsync(map -> {
            if (isDestroyed() || isFinishing()) return;
            routeMap = map;
            map.setLocale(AppLanguage.current(this).speechLocale());
            mapLayout.attachMap(map);
            map.setLayerGroupEnabled(NaverMap.LAYER_GROUP_TRANSIT, true);
            map.getUiSettings().setZoomControlEnabled(false);
            map.getUiSettings().setCompassEnabled(false);
            map.getUiSettings().setTiltGesturesEnabled(false);
            map.setOnMapClickListener((point, position) -> toggleMapPanels());
            cameraListener = (reason, animated) -> {
                if (reason == CameraUpdate.REASON_GESTURE && followHeading) {
                    // 방향 추적 중에도 사용자가 지도를 끌어 둘러볼 수 있게 잠시 카메라 따라가기를 멈춘다.
                    lastMapGestureAt = SystemClock.uptimeMillis();
                    followPausedByGesture = true;
                    binding.getRoot().removeCallbacks(resumeFollowCamera);
                    binding.getRoot().postDelayed(resumeFollowCamera, FOLLOW_PAUSE_AFTER_GESTURE_MS + 50);
                }
                updateCompass();
            };
            map.addOnCameraChangeListener(cameraListener);
            updateCompass();
            Marker marker = new Marker(destination);
            marker.setIcon(OverlayImage.fromResource(R.drawable.route_destination_pin));
            marker.setWidth(dp(21));
            marker.setHeight(dp(26));
            marker.setCaptionColor(getColor(R.color.text_primary));
            marker.setCaptionHaloColor(getColor(R.color.bg_base));
            marker.setCaptionText(siteName);
            marker.setGlobalZIndex(1001);
            marker.setMap(map);
            destinationMarker = marker;
            routeMapLoaded = () -> {
                if (mapReady || isDestroyed() || isFinishing()) return;
                mapReady = true;
                updateMapVisibility();
                paintRoute();
                updateFollowCamera();
            };
            map.addOnLoadListener(routeMapLoaded);
            if (map.isLoaded()) routeMapLoaded.onLoad();
        });
        binding.routeMapStatus.postDelayed(() -> {
            if (!isDestroyed() && !mapReady) binding.routeMapStatus.setText(R.string.directions_map_unavailable);
        }, 8_000);
    }

    private void selectMode(DirectionsMode next) {
        originPicker.dismiss();
        if (mode != next) {
            cancelRouteRequest();
            clearResults();
            mode = next;
        }
        if (!startAutomaticRoute()) render();
    }

    private boolean startAutomaticRoute() {
        if (preview || !supportsLiveRoute() || findingLocation || routeCall != null
                || !routes.isEmpty()) return false;
        if (selectedOrigin == null
                && checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) return false;
        requestRoute(false);
        return true;
    }

    private boolean supportsLiveRoute() {
        return directions.configured() && siteId != null;
    }

    private boolean canShowDriveExample() {
        return mode == DirectionsMode.DRIVE && routeMessage == R.string.directions_drive_service_unavailable;
    }

    private void requestRoute(boolean interactive) {
        cancelRouteRequest();
        clearResults();
        if (selectedOrigin != null) {
            loadRoute(selectedOrigin.position());
        } else {
            findingLocation = true;
            render();
            if (interactive) location.request();
            else location.requestAutomatically();
        }
    }

    private void loadRoute(LatLng origin) {
        findingLocation = false;
        if (origin.latitude == lat && origin.longitude == lng) {
            routeMessage = R.string.directions_same_location;
            render();
            return;
        }
        routeOriginPoint = origin;
        int request = ++requestVersion;
        routeCall = directions.load(siteId, mode, origin.latitude, origin.longitude, mode == DirectionsMode.WALK, (items, status) ->
                runOnUiThread(() -> {
                    if (request != requestVersion || isDestroyed() || isFinishing()) return;
                    routeCall = null;
                    routes = mode == DirectionsMode.TRANSIT ? optimalFirst(items) : items;
                    if (items.isEmpty()) {
                        routeMessage = switch (status) {
                            case 200 -> R.string.directions_no_result;
                            case 422 -> R.string.directions_same_location;
                            case 429 -> R.string.directions_limit;
                            case 503 -> mode == DirectionsMode.DRIVE ? R.string.directions_drive_service_unavailable
                                    : R.string.directions_service_unavailable;
                            default -> R.string.directions_request_error;
                        };
                    }
                    if (!items.isEmpty()) {
                        if (resumeGuidance) selectedRoute = Math.min(restoredRoute, routes.size() - 1);
                        choosingTransit = !resumeGuidance && mode == DirectionsMode.TRANSIT;
                        if (!choosingTransit) loadWalkingConnections();
                    }
                    if (resumeGuidance && !items.isEmpty()) {
                        resumeGuidance = false;
                        render();
                        startGuidance();
                    } else {
                        resumeGuidance = false;
                        render();
                        paintRoute();
                    }
                }));
        render();
    }

    private static List<DirectionsApi.Route> optimalFirst(List<DirectionsApi.Route> items) {
        List<DirectionsApi.Route> sorted = new ArrayList<>(items);
        sorted.sort((a, b) -> Boolean.compare(!a.labels().contains("OPTIMAL"), !b.labels().contains("OPTIMAL")));
        return sorted;
    }

    private void cancelRouteRequest() {
        requestVersion++;
        findingLocation = false;
        recenterLocation = false;
        if (location != null) location.cancel();
        if (routeCall != null) routeCall.cancel();
        routeCall = null;
    }

    private void clearResults() {
        choosingTransit = false;
        walkingConnections.clear();
        routes = List.of();
        selectedRoute = 0;
        walkingPreference = "FASTEST";
        routeMessage = 0;
        paintRoute();
    }

    private void paintRoute() {
        for (PolylineOverlay line : routeLines) line.setMap(null);
        routeLines.clear();
        guideMarkers.clear();
        if (!mapReady) return;
        if (routes.isEmpty() || preview || choosingTransit) {
            if (destinationMarker != null) destinationMarker.setPosition(new LatLng(lat, lng));
            return;
        }
        DirectionsApi.Route selected = routes.get(selectedRoute);
        List<DirectionsApi.Step> steps = walkingConnections.steps(selected);
        updateArrivalMarker(steps);
        List<LatLng> bounds = new ArrayList<>();
        if (!guiding && mode == DirectionsMode.WALK) {
            for (DirectionsApi.Route option : routes) {
                if (option == selected) continue;
                for (var step : option.steps()) {
                    if (step.points().size() < 2) continue;
                    PolylineOverlay line = new PolylineOverlay();
                    line.setCoords(step.points());
                    line.setColor(getColor(R.color.directions_inactive));
                    line.setWidth(dp(5));
                    line.setGlobalZIndex(999);
                    line.setMap(routeMap);
                    routeLines.add(line);
                    bounds.addAll(step.points());
                }
            }
        }
        for (DirectionsApi.Step step : steps) {
            if (step.points().size() < 2) continue;
            PolylineOverlay line = new PolylineOverlay();
            line.setCoords(step.points());
            line.setWidth(dp(5));
            line.setGlobalZIndex(1000);
            line.setColor(RouteGuidanceMarkers.color(this, step));
            if (!"WALKING".equals(selected.type()) && "WALKING".equals(step.type())) {
                line.setPattern(dp(4), dp(5));
            }
            line.setMap(routeMap);
            routeLines.add(line);
            bounds.addAll(step.points());
        }
        if (guiding || mode == DirectionsMode.TRANSIT) {
            guideMarkers.show(routeMap, selected, steps);
        }
        if (bounds.size() >= 2) {
            androidx.core.view.OneShotPreDrawListener.add(binding.routeMapHost, () -> {
                if (routeMap == null || preview || routes.isEmpty() || routes.get(selectedRoute) != selected) return;
                mapLayout.updateViewport();
                if (guiding && followHeading) {
                    updateFollowCamera();
                    return;
                }
                routeMap.moveCamera(CameraUpdate.fitBounds(LatLngBounds.from(bounds),
                        dp(24), dp(24), dp(mapLayout.isLandscape() ? 24 : 64), dp(24)));
            });
        }
    }

    private void loadWalkingConnections() {
        if (mode != DirectionsMode.TRANSIT || routes.isEmpty()) return;
        walkingConnections.load(siteId, routes.get(selectedRoute), routeOriginPoint, new LatLng(lat, lng), () -> {
            if (isFinishing() || isDestroyed()) return;
            if (guiding) updateGuidanceRoute(routes.get(selectedRoute));
            paintRoute();
        });
    }

    private void updateArrivalMarker(List<DirectionsApi.Step> steps) {
        if (destinationMarker == null) return;
        for (int i = steps.size() - 1; i >= 0; i--) {
            DirectionsApi.Step step = steps.get(i);
            LatLng endpoint = TransitWalkingConnections.lastPoint(step);
            if (endpoint == null) continue;
            if ("WALKING".equals(step.type()) || "DRIVING".equals(step.type())) {
                destinationMarker.setPosition(endpoint);
                return;
            }
            break;
        }
        destinationMarker.setPosition(new LatLng(lat, lng));
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void moveMap(CameraUpdate update) {
        if (mapReady && !preview) routeMap.moveCamera(update);
    }

    private void updateCompass() {
        double angle = (360 - routeMap.getCameraPosition().bearing) % 360;
        binding.routeNorth.setImageLevel((int) Math.round(angle / 360 * 10_000));
    }

    private void toggleFollowHeading() {
        if (mapReady) setFollowHeading(!followHeading);
    }

    private void setFollowHeading(boolean enabled) {
        followHeading = enabled;
        lastMapGestureAt = 0;
        followPausedByGesture = false;
        binding.getRoot().removeCallbacks(resumeFollowCamera);
        binding.routeNorth.setSelected(followHeading);
        binding.routeNorth.setContentDescription(getString(followHeading
                ? R.string.directions_follow_heading_off : R.string.directions_follow_heading_on));
        binding.routeNorth.setBackgroundTintList(followHeading
                ? ColorStateList.valueOf(getColor(R.color.accent_dokkaebi)) : null);
        if (routeMap != null) routeMap.getUiSettings().setRotateGesturesEnabled(!followHeading);
        if (followHeading) {
            startCourseUpdates();
            if (currentFix == null && checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                    != PackageManager.PERMISSION_GRANTED) location.request();
            updateFollowCamera();
        } else if (!guiding) {
            stopCourseUpdates();
        }
    }

    private void startCourseUpdates() {
        if (trackingCourse || preview || locationManager == null
                || !getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.RESUMED)
                || checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                        != PackageManager.PERMISSION_GRANTED) return;
        try {
            locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, courseListener);
            trackingCourse = true;
        } catch (IllegalArgumentException | SecurityException ignored) {
            // Device heading remains available when GPS course updates cannot be registered.
        }
    }

    private void stopCourseUpdates() {
        if (!trackingCourse) return;
        trackingCourse = false;
        locationManager.removeUpdates(courseListener);
        courseAnchor = null;
        courseBearing = null;
    }

    private void updateCurrentFix(Location fix) {
        currentFix = fix;
        binding.getRoot().removeCallbacks(expireFix);
        long age = (SystemClock.elapsedRealtimeNanos() - fix.getElapsedRealtimeNanos()) / 1_000_000;
        binding.getRoot().postDelayed(expireFix, Math.max(0, MapLocationFix.MAX_AGE_MS - age));
        refreshMapOrigins();
        if (guiding) {
            guidancePanel.onPositionChanged(fix);
            if (isDrivingGuidance()) updateDrivingInstruction();
        }
    }

    private void recordCourse(Location fix) {
        long time = fix.getElapsedRealtimeNanos();
        if (fix.hasBearing() && fix.hasSpeed() && fix.getSpeed() >= 1.1f
                && (!fix.hasBearingAccuracy() || fix.getBearingAccuracyDegrees() <= 45)) {
            courseBearing = fix.getBearing();
        } else {
            Location anchor = courseAnchor;
            if (anchor == null || time - anchor.getElapsedRealtimeNanos() > 12_000_000_000L) {
                courseAnchor = fix;
                return;
            }
            float distance = anchor.distanceTo(fix);
            float minimumDistance = Math.max(6f, Math.max(anchor.getAccuracy(), fix.getAccuracy()) * 1.5f);
            if (distance < minimumDistance || time <= anchor.getElapsedRealtimeNanos()) return;
            courseBearing = (anchor.bearingTo(fix) + 360f) % 360f;
        }
        courseTimeNanos = time;
        courseAnchor = fix;
    }

    private Float travelBearing() {
        boolean recentCourse = courseBearing != null
                && SystemClock.elapsedRealtimeNanos() - courseTimeNanos < 5_000_000_000L;
        return recentCourse ? courseBearing : deviceBearing;
    }

    private void updateFollowCamera() {
        if (!followHeading || !mapReady || preview
                || !getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.RESUMED)) return;
        if (SystemClock.uptimeMillis() - lastMapGestureAt < FOLLOW_PAUSE_AFTER_GESTURE_MS) return;
        boolean resuming = followPausedByGesture;
        followPausedByGesture = false;
        CameraPosition camera = routeMap.getCameraPosition();
        Float heading = guiding && !isDrivingGuidance() && deviceBearing != null ? deviceBearing : travelBearing();
        double bearing = heading != null ? heading : camera.bearing;
        double delta = Math.abs((bearing - camera.bearing + 540) % 360 - 180);
        LatLng target = camera.target;
        double zoom = camera.zoom;
        if (guiding && currentFix != null) {
            target = new LatLng(currentFix.getLatitude(), currentFix.getLongitude());
            if (guidanceCameraNeedsZoom) {
                zoom = Math.max(camera.zoom, 17.0);
                guidanceCameraNeedsZoom = false;
            }
        }
        if (delta >= 2 || target.distanceTo(camera.target) >= 1 || zoom != camera.zoom) {
            CameraUpdate update = CameraUpdate.toCameraPosition(new CameraPosition(target, zoom, camera.tilt, bearing));
            moveMap(resuming ? update.animate(com.naver.maps.map.CameraAnimation.Easing, 450) : update);
        }
    }

    private void toggleMapPanels() {
        if (originPicker.editing()) { originPicker.dismiss(); return; }
        if (!guiding && !preview && mapReady) mapLayout.togglePanels();
    }

    private void refreshMapOrigins() {
        if (!mapReady) return;
        LocationOverlay me = routeMap.getLocationOverlay();
        refreshDrivingPosition();
        if (currentFix != null) {
            me.setPosition(new LatLng(currentFix.getLatitude(), currentFix.getLongitude()));
            me.setVisible(!preview && !isDrivingGuidance());
            if (!preview && getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.RESUMED)) {
                deviceHeading.start(currentFix);
            }
        } else {
            me.setVisible(false);
            deviceHeading.stop();
        }

        if (selectedOrigin != null && !preview) {
            if (addressOriginMarker == null) {
                addressOriginMarker = new Marker();
                addressOriginMarker.setIcon(OverlayImage.fromResource(R.drawable.route_origin_pin));
                addressOriginMarker.setWidth(dp(15));
                addressOriginMarker.setHeight(dp(15));
                addressOriginMarker.setAnchor(new PointF(.5f, .5f));
                addressOriginMarker.setGlobalZIndex(1001);
            }
            addressOriginMarker.setPosition(selectedOrigin.position());
            addressOriginMarker.setMap(routeMap);
        } else if (addressOriginMarker != null) {
            addressOriginMarker.setMap(null);
        }
    }

    private boolean isDrivingGuidance() {
        return guiding && mode == DirectionsMode.DRIVE;
    }

    private void refreshDrivingPosition() {
        if (isDrivingGuidance() && mapReady && currentFix != null) {
            guideMarkers.showDrivingPosition(routeMap, new LatLng(currentFix.getLatitude(), currentFix.getLongitude()),
                    travelBearing());
        } else {
            guideMarkers.hideDrivingPosition();
        }
    }

    private void renderHeading(Float bearing) {
        deviceBearing = bearing;
        updateFollowCamera();
        if (routeMap == null) return;
        if (isDrivingGuidance()) {
            refreshDrivingPosition();
            return;
        }
        LocationOverlay overlay = routeMap.getLocationOverlay();
        if (bearing == null) {
            if (overlay.getSubIcon() != null) overlay.setSubIcon(null);
            return;
        }
        if (headingIcon == null) headingIcon = OverlayImage.fromResource(R.drawable.map_location_heading);
        if (overlay.getSubIcon() == null) {
            overlay.setSubAnchor(new PointF(.5f, 1f));
            overlay.setSubIcon(headingIcon);
        }
        overlay.setBearing(bearing);
    }

    private void setOrigin(DirectionsApi.AddressMatch next) {
        cancelRouteRequest();
        selectedOrigin = next;
        clearResults();
        if (next != null) moveMap(CameraUpdate.scrollTo(next.position()));
        if (!startAutomaticRoute()) render();
    }

    private void showAlternatives() {
        choosingTransit = true;
        render();
        paintRoute();
    }

    private String tagName(String tag) {
        return getString(switch (tag) {
            case "FASTEST" -> R.string.route_fastest;
            case "LEAST_WALK" -> R.string.route_least_walk;
            case "BROAD" -> R.string.route_broad;
            default -> R.string.route_optimal;
        });
    }

    private void renderChoices() {
        var list = binding.routeChoices;
        list.removeAllViews();
        boolean walking = mode == DirectionsMode.WALK && !routes.isEmpty() && !routes.get(0).labels().isEmpty();
        list.setVisibility(!preview && (choosingTransit || walking) ? View.VISIBLE : View.GONE);
        if (list.getVisibility() != View.VISIBLE) {
            setTopMargin(binding.routePrimary, 24);
            return;
        }
        list.setOrientation(walking ? android.widget.LinearLayout.HORIZONTAL : android.widget.LinearLayout.VERTICAL);
        setTopMargin(list, walking ? 16 : 32);
        setTopMargin(binding.routePrimary, walking ? 16 : 24);
        for (int i = 0; i < routes.size(); i++) {
            var route = routes.get(i);
            String time = RouteDuration.fromSeconds(this, route.seconds());
            if (walking) {
                for (String tag : route.labels()) addChoice(i, tagName(tag) + "  " + time, tag);
            } else {
                addTransitChoice(i, route, time);
            }
        }
    }

    private void addChoice(int index, String text, String walkTag) {
        var button = new MaterialButton(this);
        button.setText(text);
        boolean walking = walkTag != null;
        button.setInsetTop(0);
        button.setInsetBottom(0);
        button.setMinHeight(dp(44));
        boolean active = walking && selectedRoute == index &&
                (routes.get(index).labels().size() == 1 || walkTag.equals(walkingPreference));
        button.setSelected(active);
        button.setBackgroundTintList(ColorStateList.valueOf(getColor(active ? R.color.accent_dokkaebi : R.color.bg_surface)));
        button.setTextColor(getColor(active ? R.color.bg_base : R.color.text_primary));
        button.setOnClickListener(v -> chooseRoute(index, walkTag));
        var params = walking ? new android.widget.LinearLayout.LayoutParams(0, -2, 1f)
                : new android.widget.LinearLayout.LayoutParams(-1, -2);
        if (walking && binding.routeChoices.getChildCount() > 0) params.setMarginStart(dp(8));
        if (!walking) params.bottomMargin = dp(8);
        binding.routeChoices.addView(button, params);
    }

    private void chooseRoute(int index, String walkTag) {
        choosingTransit = false;
        selectedRoute = index;
        if (walkTag != null) walkingPreference = walkTag;
        loadWalkingConnections();
        render();
        paintRoute();
    }

    /** 대중교통 경로 카드: 소요 시간·태그, 구간 비율 막대, 탈것 배지(아이콘+노선 색)를 보여 준다. */
    private void addTransitChoice(int index, DirectionsApi.Route route, String time) {
        var card = kr.doggabi.masil.databinding.ItemTransitChoiceBinding.inflate(
                getLayoutInflater(), binding.routeChoices, false);
        card.choiceTime.setText(time);

        String length = distance(route.meters());
        card.choiceMeta.setText(route.transfers() > 0
                ? getString(R.string.route_choice_meta, route.transfers(), length)
                : getString(R.string.route_choice_meta_direct, length));

        List<String> labels = new ArrayList<>(route.labels());
        labels.sort((a, b) -> Boolean.compare(!"OPTIMAL".equals(a), !"OPTIMAL".equals(b)));
        List<String> tagNames = new ArrayList<>();
        for (String tag : labels) {
            boolean optimal = "OPTIMAL".equals(tag);
            TextView pill = new TextView(this);
            pill.setText(tagName(tag));
            pill.setTextSize(12);
            pill.setTypeface(pill.getTypeface(), android.graphics.Typeface.BOLD);
            pill.setTextColor(getColor(optimal ? R.color.bg_base : R.color.accent_dokkaebi));
            pill.setBackground(roundRect(getColor(optimal ? R.color.accent_dokkaebi : R.color.accent_dokkaebi_soft), 10));
            pill.setPadding(dp(8), dp(3), dp(8), dp(3));
            var params = new android.widget.LinearLayout.LayoutParams(-2, -2);
            params.setMarginStart(dp(5));
            card.choiceTags.addView(pill, params);
            tagNames.add(tagName(tag));
        }

        card.choiceBar.setClipToOutline(true);
        card.choiceBar.setBackground(roundRect(getColor(R.color.bg_field), 3));
        List<String> rides = new ArrayList<>();
        for (var step : route.steps()) {
            boolean walking = "WALKING".equals(step.type());
            int color = walking ? getColor(R.color.border_default) : RouteGuidanceMarkers.color(this, step);
            View piece = new View(this);
            piece.setBackgroundColor(color);
            var pieceParams = new android.widget.LinearLayout.LayoutParams(0, -1, Math.max(60, step.durationSeconds()));
            if (card.choiceBar.getChildCount() > 0) pieceParams.setMarginStart(dp(2));
            card.choiceBar.addView(piece, pieceParams);
            if (walking || step.vehicleName().isBlank()) continue;

            boolean subway = "SUBWAY".equals(step.type());
            if (card.choiceRides.getChildCount() > 0) {
                TextView arrow = new TextView(this);
                arrow.setText("›");
                arrow.setTextSize(16);
                arrow.setTextColor(getColor(R.color.text_muted));
                card.choiceRides.addView(arrow);
            }
            TextView ride = new TextView(this);
            ride.setText(step.vehicleName());
            ride.setTextSize(13);
            ride.setTypeface(ride.getTypeface(), android.graphics.Typeface.BOLD);
            ride.setTextColor(Color.WHITE);
            ride.setGravity(android.view.Gravity.CENTER_VERTICAL);
            ride.setBackground(roundRect(color, 13));
            ride.setPadding(dp(8), 0, dp(10), 0);
            // 줄 높이는 마지막 배지 기준으로 잡히므로, 한글 노선명(3호선)이 숫자 배지보다 커져 잘리지 않게 높이를 맞춘다.
            ride.setIncludeFontPadding(false);
            ride.setHeight(dp(26));
            var icon = androidx.appcompat.content.res.AppCompatResources.getDrawable(this,
                    subway ? R.drawable.ic_route_subway : R.drawable.route_icon_bus).mutate();
            icon.setTint(Color.WHITE);
            icon.setBounds(0, 0, dp(14), dp(14));
            ride.setCompoundDrawablesRelative(icon, null, null, null);
            ride.setCompoundDrawablePadding(dp(4));
            card.choiceRides.addView(ride);
            String kind = getString(subway ? R.string.directions_subway : R.string.directions_bus);
            String type = subway ? "" : step.vehicleType().trim();
            rides.add(type.isEmpty() ? kind + " " + step.vehicleName() : kind + " " + type + " " + step.vehicleName());
        }

        card.getRoot().setContentDescription(getString(R.string.route_choice_description,
                tagNames.isEmpty() ? getString(routeType(route.type())) : String.join(", ", tagNames),
                time, card.choiceMeta.getText(), String.join(", ", rides)));
        card.getRoot().setOnClickListener(v -> chooseRoute(index, null));
        var params = new android.widget.LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dp(10);
        binding.routeChoices.addView(card.getRoot(), params);
    }

    private android.graphics.drawable.GradientDrawable roundRect(int color, int radiusDp) {
        var shape = new android.graphics.drawable.GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radiusDp));
        return shape;
    }

    private void setTopMargin(View view, int dpValue) {
        var params = (android.view.ViewGroup.MarginLayoutParams) view.getLayoutParams();
        if (params.topMargin == dp(dpValue)) return;
        params.topMargin = dp(dpValue);
        view.setLayoutParams(params);
    }

    private void startGuidance() {
        if (guiding || routes.isEmpty()) return;
        originPicker.dismiss();
        guiding = true;
        mapLayout.setGuiding(true);
        guidancePanel.show(binding.routeTime.getText(), binding.routeMeta.getText(),
                Math.round(binding.getRoot().getHeight() * .88f), !isDrivingGuidance());
        updateGuidanceRoute(routes.get(selectedRoute));
        followHeadingBeforeGuidance = followHeading;
        guidanceCameraNeedsZoom = true;
        if (isDrivingGuidance()) updateDrivingInstruction();
        setFollowHeading(true);
        refreshMapOrigins();
        startCourseUpdates();
        paintRoute();
    }

    private void updateDrivingInstruction() {
        List<DirectionsApi.Step> steps = routes.get(selectedRoute).steps();
        if (steps.isEmpty()) return;
        DirectionsApi.Step step = steps.get(Math.max(0, guidancePanel.currentStage()));
        if (shownDrivingStep == step) return;
        shownDrivingStep = step;
        DrivingManeuver maneuver = DrivingManeuver.from(step);
        boolean hasIcon = maneuver != DrivingManeuver.UNKNOWN;
        binding.drivingInstructionIcon.setVisibility(hasIcon ? View.VISIBLE : View.GONE);
        if (hasIcon) binding.drivingInstructionIcon.setImageBitmap(guideMarkers.maneuverIcon(maneuver));
        binding.drivingInstructionText.setText(step.guidance());
        binding.drivingInstructionCard.setVisibility(View.VISIBLE);
    }

    private void updateGuidanceRoute(DirectionsApi.Route route) {
        boolean numberSteps = "WALKING".equals(route.type()) || "DRIVING".equals(route.type());
        guidancePanel.updateRoute(walkingConnections.steps(route), numberSteps, binding.routeOrigin.getText(),
                siteName, routeOriginPoint, currentFix, route.seconds());
    }

    private void endGuidance() {
        guiding = false;
        guidancePanel.hide();
        mapLayout.setGuiding(false);
        binding.drivingInstructionCard.setVisibility(View.GONE);
        shownDrivingStep = null;
        setFollowHeading(followHeadingBeforeGuidance);
        refreshMapOrigins();
        renderHeading(deviceBearing);
        if (!followHeading) stopCourseUpdates();
        paintRoute();
    }

    private void showDetailsSheet(String title, List<RouteDetailsSheet.Segment> segments, boolean numberSteps, boolean example) {
        routeDetails.show(title, binding.routeTime.getText(),
                binding.routeMeta.getText(), binding.routeOrigin.getText(), binding.routeDestination.getText(),
                segments, numberSteps, example, Math.round(binding.getRoot().getHeight() * .9f));
    }

    private int routeType(String type) {
        return switch (type) {
            case "WALKING" -> R.string.directions_walk;
            case "DRIVING" -> R.string.directions_drive;
            case "BUS" -> R.string.directions_bus;
            case "SUBWAY" -> R.string.directions_subway;
            case "BUS_AND_SUBWAY" -> R.string.directions_bus_and_subway;
            default -> R.string.directions_transit;
        };
    }

    private String distance(int meters) {
        return meters >= 1000 ? getString(R.string.directions_distance_km, meters / 1000.0)
                : getString(R.string.directions_distance_m, meters);
    }

    @Override protected void onStart() {
        super.onStart();
        if (binding != null) render();
    }

    @Override protected void onResume() {
        super.onResume();
        if (location != null) binding.getRoot().post(() -> {
            if (getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.RESUMED)) {
                if (!entryLookupStarted) {
                    entryLookupStarted = true;
                    if (!startAutomaticRoute()) location.requestAutomatically();
                } else {
                    location.requestAutomatically();
                }
                refreshMapOrigins();
                if (followHeading || guiding) startCourseUpdates();
            }
        });
    }

    @Override protected void onPause() {
        super.onPause();
        stopCourseUpdates();
        if (deviceHeading != null) deviceHeading.stop();
    }

    @Override protected void onStop() {
        cancelRouteRequest();
        if (originPicker != null) originPicker.dismiss();
        currentFix = null;
        if (binding != null) {
            binding.getRoot().removeCallbacks(expireFix);
            refreshMapOrigins();
        }
        super.onStop();
    }

    @Override protected void onDestroy() {
        cancelRouteRequest();
        if (binding != null) binding.getRoot().removeCallbacks(resumeFollowCamera);
        if (originPicker != null) originPicker.dismiss();
        if (routeMap != null) {
            if (routeMapLoaded != null) routeMap.removeOnLoadListener(routeMapLoaded);
            if (cameraListener != null) routeMap.removeOnCameraChangeListener(cameraListener);
            routeMap.setOnMapClickListener(null);
        }
        if (addressOriginMarker != null) addressOriginMarker.setMap(null);
        if (guideMarkers != null) guideMarkers.hideDrivingPosition();
        clearResults();
        routeMap = null;
        if (mapLayout != null) mapLayout.dispose();
        super.onDestroy();
    }

    private void render() {
        renderTab(binding.routeWalk, DirectionsMode.WALK);
        renderTab(binding.routeDrive, DirectionsMode.DRIVE);
        renderTab(binding.routeTransit, DirectionsMode.TRANSIT);
        binding.routePreviewBadge.setVisibility(preview ? View.VISIBLE : View.GONE);
        String originLabel = preview ? getString(R.string.directions_preview_departure)
                : selectedOrigin == null ? getString(R.string.directions_my_location) : selectedOrigin.address();
        originPicker.setLabel(originLabel);
        boolean canEditOrigin = !preview && directions.configured();
        binding.routeOrigin.setEnabled(canEditOrigin);
        binding.originRow.setEnabled(canEditOrigin);
        binding.originRow.setClickable(canEditOrigin);
        binding.routeOriginChevron.setVisibility(canEditOrigin ? View.VISIBLE : View.GONE);
        binding.originRow.setContentDescription(canEditOrigin
                ? getString(R.string.directions_change_origin) + ", " + originLabel : null);
        binding.routeDestination.setText(preview ? getString(R.string.directions_preview_destination) : siteName);
        updateMapVisibility();

        String modeName = getString(mode.label);
        boolean live = !preview && supportsLiveRoute();
        boolean hasRoute = live && !routes.isEmpty();
        boolean busy = live && (findingLocation || routeCall != null);
        boolean showMetrics = preview || hasRoute;
        mapLayout.setHasRoute(!routes.isEmpty());
        binding.routeMetrics.setVisibility(showMetrics ? View.VISIBLE : View.GONE);
        binding.routeResultTitle.setVisibility(showMetrics ? View.GONE : View.VISIBLE);
        binding.routeNote.setVisibility(showMetrics ? View.GONE : View.VISIBLE);
        binding.routePrimary.setVisibility(preview || live && !busy ? View.VISIBLE : View.GONE);
        binding.routePrimary.setEnabled(!busy);
        boolean hasAlternatives = live && hasRoute && mode == DirectionsMode.TRANSIT;
        binding.routePreviewOpen.setVisibility(preview || live && !hasRoute && !canShowDriveExample()
                || live && hasRoute && !hasAlternatives ? View.GONE : View.VISIBLE);
        binding.routePreviewOpen.setBackgroundTintList(ColorStateList.valueOf(
                live ? Color.TRANSPARENT : getColor(R.color.bg_surface)));
        binding.routePreviewOpen.setText(live && !canShowDriveExample()
                ? hasAlternatives ? R.string.directions_alternatives : R.string.directions_retry
                : R.string.directions_preview_open);
        if (preview) {
            binding.routePreviewMap.show(mode);
            binding.routeTime.setText(RouteDuration.fromMinutes(this, mode.exampleMinutes));
            binding.routeMeta.setText(mode.exampleMeta);
            binding.routePrimary.setText(getString(R.string.directions_preview_details, modeName));
        } else if (hasRoute) {
            DirectionsApi.Route route = routes.get(selectedRoute);
            binding.routeTime.setText(RouteDuration.fromSeconds(this, route.seconds()));
            String distanceText = getString("DRIVING".equals(route.type()) ? R.string.directions_distance_naver
                    : R.string.directions_distance_provider, distance(route.meters()));
            binding.routeMeta.setText(route.transfers() < 0 ? distanceText
                    : getString(R.string.directions_transfers, distanceText, route.transfers()));
            binding.routePrimary.setText(R.string.directions_start_guidance);
        } else if (live) {
            binding.routeResultTitle.setText(getString(R.string.directions_live_title, modeName));
            binding.routeNote.setText(findingLocation ? R.string.directions_location_loading
                    : busy ? mode == DirectionsMode.DRIVE ? R.string.directions_drive_loading : R.string.directions_route_loading
                    : routeMessage != 0 ? routeMessage : selectedOrigin == null
                    ? mode == DirectionsMode.DRIVE ? R.string.directions_drive_ready : R.string.directions_ready
                    : R.string.directions_selected_origin);
            binding.routePrimary.setText(busy ? R.string.directions_wait
                    : routeMessage != 0 ? R.string.directions_retry : selectedOrigin == null
                    ? R.string.directions_search : R.string.directions_route_from_origin);
        } else {
            binding.routeResultTitle.setText(getString(R.string.directions_pending_title, modeName));
            binding.routeNote.setText(R.string.directions_pending_body);
        }
        renderChoices();
        mapLayout.setSummaryHidden(choosingTransit);
        if (choosingTransit) {
            binding.routePrimary.setVisibility(View.GONE);
            binding.routePreviewOpen.setVisibility(View.GONE);
        }
    }

    private void updateMapVisibility() {
        // Keep the SDK view measured behind the preview so a load event can still arrive.
        binding.routeMapHost.setVisibility(preview ? View.INVISIBLE : View.VISIBLE);
        binding.routeMapStatus.setVisibility(preview || mapReady ? View.GONE : View.VISIBLE);
        binding.routePreviewMap.setVisibility(preview ? View.VISIBLE : View.GONE);
        binding.routeMapControls.setVisibility(!preview && mapReady ? View.VISIBLE : View.GONE);
        if (preview && deviceHeading != null) deviceHeading.stop();
        if (mapReady) refreshMapOrigins();
        if (followHeading || guiding) {
            if (preview) stopCourseUpdates();
            else startCourseUpdates();
        }
    }

    private void renderTab(MaterialButton button, DirectionsMode tabMode) {
        boolean selected = mode == tabMode;
        int foreground = getColor(selected ? R.color.bg_base : R.color.text_muted);
        button.setChecked(selected);
        button.setTextColor(foreground);
        button.setIconTint(ColorStateList.valueOf(foreground));
        button.setBackgroundTintList(ColorStateList.valueOf(getColor(
                selected ? R.color.accent_dokkaebi : R.color.bg_base)));
    }

    private void showExampleDetails() {
        String[] instructions = getString(mode.exampleSteps).split("\n");
        List<RouteDetailsSheet.Segment> segments = new ArrayList<>();
        for (int i = 0; i < instructions.length; i++) {
            String type = mode == DirectionsMode.DRIVE ? "DRIVING"
                    : mode == DirectionsMode.TRANSIT && i == 1 ? "BUS" : "WALKING";
            segments.add(new RouteDetailsSheet.Segment(type, instructions[i], -1, -1, List.of()));
        }
        String title = getString(R.string.directions_preview_recommendation, getString(mode.label));
        showDetailsSheet(title, segments, mode == DirectionsMode.WALK, true);
    }
}
