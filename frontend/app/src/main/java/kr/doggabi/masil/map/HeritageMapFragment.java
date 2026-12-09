package kr.doggabi.masil.map;

import android.content.Intent;
import android.view.Surface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.text.Editable;
import android.text.TextWatcher;
import android.text.Html;
import android.text.method.LinkMovementMethod;
import android.view.inputmethod.InputMethodManager;
import android.content.Context;
import android.content.res.Configuration;
import androidx.activity.OnBackPressedCallback;
import androidx.lifecycle.ViewModelProvider;
import com.naver.maps.geometry.LatLngBounds;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import kr.doggabi.masil.site.Site;
import kr.doggabi.masil.site.SiteRepository;
import kr.doggabi.masil.site.StoryContent;
import kr.doggabi.masil.databinding.ItemSiteFallbackBinding;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;
import com.naver.maps.geometry.LatLng;
import com.naver.maps.map.CameraAnimation;
import com.naver.maps.map.CameraPosition;
import com.naver.maps.map.CameraUpdate;
import com.naver.maps.map.MapFragment;
import com.naver.maps.map.NaverMap;
import com.naver.maps.map.NaverMapOptions;
import com.naver.maps.map.NaverMapSdk;

import kr.doggabi.masil.BuildConfig;
import kr.doggabi.masil.R;
import kr.doggabi.masil.collection.CollectionHooks;
import kr.doggabi.masil.collection.ListeningBundle;
import kr.doggabi.masil.narration.NarrationActivity;
import kr.doggabi.masil.narration.NarrationPlayer;
import kr.doggabi.masil.narration.NarrationTopic;
import kr.doggabi.masil.narration.NarrationViewModel;
import kr.doggabi.masil.databinding.FragmentHeritageMapBinding;

/** Map and public place data have independent lifecycles and failure states. */
public class HeritageMapFragment extends Fragment {
    private static final String STATE_CATEGORY = "map.category";
    // Display viewport only; never used as a heritage marker, entrance, or AI location.
    private static final CameraPosition INITIAL_CAMERA =
            new CameraPosition(new LatLng(37.60, 127.02), 12);
    // Initial UX threshold only, separate from GPS and HTTP timeouts.
    private static final long MAP_WAIT_MS = 10_000L;

    private String selectedStorySiteId, selectedStoryId;
    private FragmentHeritageMapBinding binding;
    private NaverMap map;
    private NaverMapSdk sdk;
    private NaverMapSdk.OnAuthFailedListener authListener;
    private NaverMap.OnLoadListener loadListener;
    private NaverMap.OnCameraChangeListener heritageCameraListener;
    private NaverMap.OnCameraIdleListener areaCameraIdleListener;
    private boolean cameraMoving;
    private static final long SEARCH_DEBOUNCE_MS = 300;
    private final Runnable applySearchInput = this::applySearchInput;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private int generation;
    private MapViewModel model;
    private SiteMarkerRenderer markers;
    private HeritagePointRenderer heritageMarkers;
    private List<HeritagePoint> heritagePoints = Collections.emptyList();
    private java.util.Map<String, SiteVisitingInfo> visitingInfo = Collections.emptyMap();
    private kr.doggabi.masil.ui.SheetDialog visitingDialog;
    private androidx.appcompat.app.AlertDialog heritageDialog;
    private SiteRepository.State data;
    private List<Site> visibleSites = Collections.emptyList();
    private List<Site> mapSites = Collections.emptyList();
    private CameraPosition restoredCamera;
    private boolean mapProblem, initialFitScheduled;
    private OnBackPressedCallback previewBack;
    private final DateTimeFormatter dateFormat = DateTimeFormatter.ofPattern("MM.dd HH:mm").withZone(ZoneId.systemDefault());
    private boolean authFailed;
    /** 지도를 넓게 보려고 상단 검색·분류·결과 막대를 위로 밀어 숨긴 상태. 화면을 다시 만들면 보이는 상태로 돌아간다. */
    private boolean topChromeHidden;
    private boolean previewSuppressed, overlayAllowsPreview = true;
    private int narrationOverlayInset;
    private String detailSiteId;
    /** 해설 화면(NarrationActivity) 안에 있을 때만 있는 재생 상태. 주제 카드가 쓴다. */
    private NarrationViewModel narration;
    private final List<View> topicCards = new ArrayList<>();
    private String topicSiteId;
    @Nullable private ListeningBundle detailListeningBundle;
    @Nullable private String detailBasicStoryId;
    private long scheduledMapFocus = -1;
    private kr.doggabi.masil.bookmark.BookmarkButtons bookmarks;
    private kr.doggabi.masil.location.MapLocationController mapLocation;
    private android.location.Location locationFix;
    private DeviceHeading deviceHeading;
    private LocationHeadingOverlay headingOverlay;
    private boolean locating;
    private long automaticLocationFocusTicket;
    private Integer pendingNearbyCategory;
    private Boolean lastNearbyEmpty, lastAreaEmpty;
    private Snackbar nearbyNotice;
    private kr.doggabi.masil.ui.SheetDialog filterDialog;

    @Override public void onCreate(@Nullable Bundle state) {
        super.onCreate(state);
        bookmarks = new kr.doggabi.masil.bookmark.BookmarkButtons(this);
        headingOverlay = new LocationHeadingOverlay(requireContext());
        deviceHeading = new DeviceHeading(requireContext(), () -> {
            android.view.Display display = binding == null ? null : binding.getRoot().getDisplay();
            return display == null ? Surface.ROTATION_0 : display.getRotation();
        }, this::renderDeviceHeading);
        mapLocation = new kr.doggabi.masil.location.MapLocationController(this, (fix, automatic) -> {
            locationFix = fix;
            if (binding == null) return;
            if (map != null) {
                map.getLocationOverlay().setVisible(fix != null);
                if (fix != null) {
                    LatLng position = new LatLng(fix.getLatitude(), fix.getLongitude());
                    map.getLocationOverlay().setPosition(position);
                    if (detailSiteId == null && !model.selection.listMode
                            && (!automatic || (model.mapFocus.ticket() == automaticLocationFocusTicket
                            && model.mapFocus.pendingSiteId() == null && model.selection.candidateSiteId == null
                            && !model.selection.searchMode
                            && overlayAllowsPreview && filterDialog == null && !isHidden()))) {
                        model.mapFocus.cancel();
                        model.selection.cameraFitted = true;
                        if (automatic) model.selection.searchMovement.reset();
                        else model.selection.searchMovement.onUserMove();
                        map.moveCamera(CameraUpdate.scrollTo(position));
                    }
                }
            }
            updateDeviceHeading();
            if (fix != null && pendingNearbyCategory != null) {
                int category = pendingNearbyCategory;
                pendingNearbyCategory = null;
                applyMapFilters(category, fix);
            } else renderData();
        }, loading -> {
            if (locating == loading) return;
            locating = loading;
            if (binding == null) return;
            binding.myLocation.setEnabled(!loading);
            binding.myLocation.setContentDescription(getString(loading ? R.string.map_location_loading : R.string.map_my_location));
            binding.myLocation.setAlpha(loading ? .5f : 1f);
            renderData();
        });
        mapLocation.setOnUnavailableListener(() -> pendingNearbyCategory = null);
    }

    @Override public void onStart() {
        super.onStart();
        bookmarks.start();
        if (model != null) model.refreshIfDue();
    }

    @Override public void onResume() {
        super.onResume();
        startEntryLocation();
        updateDeviceHeading();
    }

    @Override public void onPause() {
        deviceHeading.stop();
        super.onPause();
    }

    private void updateDeviceHeading() {
        if (binding != null && isResumed() && !isHidden() && map != null && !authFailed && locationFix != null) {
            deviceHeading.start(locationFix);
        } else {
            deviceHeading.stop();
        }
    }

    private void renderDeviceHeading(@Nullable Float bearing) {
        headingOverlay.setBearing(map, bearing);
    }

    private void startEntryLocation() {
        if (binding == null || map == null || model == null || isHidden()
                || !getLifecycle().getCurrentState().isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)
                || model.entryLocationAttempted) return;
        model.entryLocationAttempted = true;
        automaticLocationFocusTicket = model.mapFocus.ticket();
        mapLocation.requestAutomatically();
    }

    @Nullable @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentHeritageMapBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        model = new ViewModelProvider(this).get(MapViewModel.class);
        if (requireActivity() instanceof NarrationActivity) {
            narration = new ViewModelProvider(requireActivity()).get(NarrationViewModel.class);
            narration.refreshContentLanguage();
            narration.topicPlayback().observe(getViewLifecycleOwner(), this::renderTopics);
        }
        markers = new SiteMarkerRenderer(requireContext());
        heritagePoints = loadHeritagePoints(requireContext());
        android.content.Context context = requireContext();
        visitingInfo = kr.doggabi.masil.core.AppAssets.parsed("site-visiting-info-v1.json", () -> Collections.unmodifiableMap(
                SiteVisitingInfo.parse(kr.doggabi.masil.core.AppAssets.text(context, "site-visiting-info-v1.json"))), Collections.emptyMap());
        heritageMarkers = new HeritagePointRenderer(requireContext(), heritagePoints, this::showHeritagePoint);
        binding.heritageAttribution.setOnClickListener(v -> showHeritageSources());
        if (savedInstanceState != null) {
            selectedStorySiteId = savedInstanceState.getString("selectedStorySiteId");
            selectedStoryId = savedInstanceState.getString("selectedStoryId");
            previewSuppressed = savedInstanceState.getBoolean("previewSuppressed");
            detailSiteId = savedInstanceState.getString("detailSiteId");
            String pendingFocus = savedInstanceState.getString("pendingMapFocus");
            if (savedInstanceState.getBoolean("pendingMapPreview")) model.mapFocus.requestPreview(pendingFocus);
            else if (pendingFocus != null) model.mapFocus.request(pendingFocus);
            model.selection.category = savedInstanceState.getInt(STATE_CATEGORY, 0);
            model.selection.query = savedInstanceState.getString("query", "");
            model.selection.candidateSiteId = savedInstanceState.getString("candidate");
            model.selection.listMode = savedInstanceState.getBoolean("listMode");
            String savedSort = savedInstanceState.getString("listSort", SiteListSort.ACCURACY.name());
            model.selection.listSort = SiteListSort.ACCURACY.name().equals(savedSort)
                    ? SiteListSort.ACCURACY : SiteListSort.DISTANCE;
            String defaultCenter = "USER_LOCATION".equals(savedSort)
                    ? SiteListSort.Center.USER.name() : SiteListSort.Center.MAP.name();
            model.selection.listCenter = SiteListSort.Center.valueOf(savedInstanceState.getString("listCenter", defaultCenter));
            model.selection.searchMode = savedInstanceState.getBoolean("searchMode");
            model.selection.cameraFitted = savedInstanceState.getBoolean("cameraFitted");
            model.selection.areaSearch.restore(savedInstanceState.getDoubleArray("searchArea"),
                    savedInstanceState.getBoolean("searchAreaPending"));
            double[] camera = savedInstanceState.getDoubleArray("camera");
            if (camera != null && camera.length == 5) restoredCamera = new CameraPosition(new LatLng(camera[0], camera[1]), camera[2], camera[3], camera[4]);
        }
        binding.getRoot().setFocusableInTouchMode(true);
        binding.getRoot().requestFocus();
        binding.searchInput.setText(model.selection.query);
        binding.searchInput.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (binding.searchInput.hasFocus()) {
                    model.mapFocus.cancel();
                    model.selection.searchMode = true;
                    model.selection.listMode = true;
                }
                handler.removeCallbacks(applySearchInput);
                binding.clearSearch.setVisibility(s.length() == 0 ? View.GONE : View.VISIBLE);
                if (s.toString().trim().isEmpty()) applySearchInput();
                else handler.postDelayed(applySearchInput, SEARCH_DEBOUNCE_MS);
            }
            public void afterTextChanged(Editable text) { }
        });
        binding.searchInput.setOnFocusChangeListener((v, focused) -> {
            if (focused) {
                model.mapFocus.cancel();
                // A new text search covers all places, including outside the last map region.
                model.selection.areaSearch.clear();
                resetAreaSearchMovement();
                model.selection.searchMode = true;
                model.selection.listMode = true;
                setTopChromeHidden(false);
                renderData();
            }
        });
        binding.searchInput.setOnEditorActionListener((v, action, event) -> { applySearchInput(); hideKeyboard(); return true; });
        binding.searchBack.setOnClickListener(v -> closeSearch());
        binding.mapFilter.setOnClickListener(v -> showMapFilters());
        binding.clearSearch.setOnClickListener(v -> binding.searchInput.setText(""));
        binding.toggleList.setOnClickListener(v -> { applySearchInput(); model.mapFocus.cancel(); model.selection.listMode = !model.selection.listMode; model.selection.searchMode = false; hideKeyboard(); renderData(); });
        binding.searchThisArea.setOnClickListener(v -> searchThisArea());
        previewBack = new OnBackPressedCallback(false) {
            @Override public void handleOnBackPressed() {
                if (detailSiteId != null) closeDetail();
                else if (model.selection.searchMode) closeSearch();
                else { model.selection.candidateSiteId = null; renderData(); }
            }
        };
        requireActivity().getOnBackPressedDispatcher().addCallback(getViewLifecycleOwner(), previewBack);
        model.state().observe(getViewLifecycleOwner(), state -> {
            if (data != null && data.response != state.response) {
                cancelLocationStart();
                cancelPlaceChange();
            }
            data = state; renderData();
        });
        getParentFragmentManager().setFragmentResultListener(MapFocusRequest.RESULT_KEY,
                getViewLifecycleOwner(), (key, request) -> browseFromCollection(request.getString(MapFocusRequest.SITE_ID_KEY)));
        kr.doggabi.masil.ui.PhotoAppBar.bindQuickReturn(binding.detail.detailScroll, binding.detail.detailPhoto,
                binding.detail.detailAppBarSurface, binding.detail.detailAppBar, binding.detail.detailAppBarTitle);
        binding.detail.detailBack.setOnClickListener(v -> closeDetail());
        binding.myLocation.setOnClickListener(v -> mapLocation.request());
        binding.zoomIn.setOnClickListener(v -> moveMapForAreaSearch(CameraUpdate.zoomIn()));
        binding.zoomOut.setOnClickListener(v -> moveMapForAreaSearch(CameraUpdate.zoomOut()));
        binding.north.setOnClickListener(v -> resetMapNorth());
        binding.retryMap.setOnClickListener(v -> connectMap(true));
        // 미리보기 카드를 아래로 밀면 닫기(X) 버튼과 같이 카드만 닫는다.
        binding.previewScroll.setOnDismissListener(this::dismissPreview);
        binding.previewScroll.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,oright,ob) -> { updateMapControls(); updateMapPadding(); });
        binding.getRoot().addOnLayoutChangeListener((v,l,t,r,b,ol,ot,oright,ob) -> { updateMapControls(); updateMapPadding(); });
        connectMap(false);
    }

    /** 지도 지점 목록. 화면 언어마다 한 번만 읽고, 지도 화면을 다시 만들 때는 그 목록을 쓴다. */
    private static List<HeritagePoint> loadHeritagePoints(android.content.Context context) {
        String language = kr.doggabi.masil.site.LocalizedContent.tag(context);
        return kr.doggabi.masil.core.AppAssets.parsed("map/points@" + language, () -> {
            List<HeritagePoint> loadedPoints = new ArrayList<>();
            for (String asset : new String[]{"map/site-map-points-v3.json", "map/uireung-naver-points-v1.json"}) {
                try {
                    List<HeritagePoint> catalog = HeritagePoint.parse(kr.doggabi.masil.core.AppAssets.text(context, asset));
                    for (HeritagePoint point : catalog)
                        if (loadedPoints.stream().anyMatch(existing -> existing.id.equals(point.id)))
                            throw new IllegalArgumentException("Duplicate landmark across catalogs");
                    loadedPoints.addAll(HeritagePoint.translated(catalog,
                            kr.doggabi.masil.site.LocalizedContent.overlay(context, "map/points.json")));
                } catch (java.io.IOException | org.json.JSONException | IllegalArgumentException error) {
                    android.util.Log.w("HeritageMap", "Landmark catalog unavailable: " + asset);
                }
            }
            return Collections.unmodifiableList(loadedPoints);
        }, Collections.<HeritagePoint>emptyList());
    }

    private void connectMap(boolean retry) {
        if (binding == null || getChildFragmentManager().isStateSaved()) return;
        releaseListeners();
        markers.clear();
        mapProblem = false;
        cameraMoving = false;
        paddingTop = paddingRight = paddingBottom = -1;
        final int request = ++generation;
        authFailed = false;
        controlsEnabled(false);
        if (getString(R.string.naver_map_key_id).trim().isEmpty()) {
            // Do not instantiate the SDK without a key, including after view recreation.
            showStatus(R.string.map_setup_title, R.string.map_setup_body, false);
            mapProblem = true; renderData();
            return;
        }
        showStatus(R.string.map_loading_title, R.string.map_loading_body, false);
        sdk = NaverMapSdk.getInstance(requireContext());
        authListener = error -> handler.post(() -> {
            if (!current(request)) return;
            authFailed = true;
            updateDeviceHeading();
            mapProblem = true;
            handler.removeCallbacksAndMessages(null);
            controlsEnabled(false);
            showStatus(R.string.map_error_title, R.string.map_error_body, true);
            renderData();
        });
        sdk.setOnAuthFailedListener(authListener);
        FragmentManager fm = getChildFragmentManager();
        MapFragment child = (MapFragment) fm.findFragmentById(R.id.naverMapHost);
        CameraPosition previousCamera = map == null ? restoredCamera : map.getCameraPosition();
        map = null;
        if (retry && child != null) {
            fm.beginTransaction().remove(child).commitNow();
            child = null;
        }
        if (child == null) {
            NaverMapOptions options = new NaverMapOptions()
                    .locale(mapLocale())
                    .mapType(NaverMap.MapType.Basic)
                    .nightModeEnabled(true)
                    .symbolScale(1f)
                    .camera(previousCamera == null ? INITIAL_CAMERA : previousCamera);
            child = MapFragment.newInstance(options);
            fm.beginTransaction().add(R.id.naverMapHost, child).commitNow();
        }
        child.getMapAsync(ready -> {
            if (!current(request) || authFailed) return;
            map = ready;
            if (locationFix != null) {
                ready.getLocationOverlay().setPosition(new LatLng(locationFix.getLatitude(), locationFix.getLongitude()));
                ready.getLocationOverlay().setVisible(true);
            }
            updateDeviceHeading();
            updateNorthCompass();
            heritageCameraListener = (reason, animated) -> {
                cameraMoving = true;
                headingOverlay.updateZoom(ready);
                if (markers != null) markers.updateZoom(ready);
                updateNorthCompass();
                if (reason == CameraUpdate.REASON_GESTURE) {
                    model.selection.cameraFitted = true;
                    model.mapFocus.cancel();
                    model.selection.searchMovement.onUserMove();
                }
                updateAreaSearchButton();
                updateHeritageAttribution();
            };
            ready.addOnCameraChangeListener(heritageCameraListener);
            areaCameraIdleListener = () -> {
                if (!current(request)) return;
                cameraMoving = false;
                updateNorthCompass();
                updateAreaSearchMovement();
                updateAreaSearchButton();
                if (model.selection.listMode && model.selection.listSort != SiteListSort.ACCURACY) renderData();
                highlightEntryMarkers();
            };
            ready.addOnCameraIdleListener(areaCameraIdleListener);
            ready.setLocale(mapLocale());
            applyBuiltInWayfinding(ready);
            applyWayfindingStyle(ready, request);
            ready.getUiSettings().setZoomControlEnabled(false);
            ready.getUiSettings().setCompassEnabled(false);
            ready.getUiSettings().setLocationButtonEnabled(false);
            // Retain the provider logo; pad it away from the raised center navigation.
            ready.setContentPadding(0, dp(180), 0, dp(45));
            if (restoredCamera != null) {
                ready.moveCamera(CameraUpdate.toCameraPosition(restoredCamera)); restoredCamera = null;
            }
            ready.setOnMapClickListener((point, position) -> {
                // 미리보기를 닫거나 검색 입력을 끝내는 탭은 그 일만 한다. 지도 빈 곳을 그냥 탭하면 상단 UI를 숨기거나 다시 보인다.
                boolean dismissing = binding != null && (binding.previewScroll.getVisibility() == View.VISIBLE
                        || binding.searchInput.hasFocus());
                model.mapFocus.cancel(); model.selection.candidateSiteId = null; hideKeyboard(); renderData();
                if (!dismissing && !model.selection.listMode) setTopChromeHidden(!topChromeHidden);
            });
            renderData();
            controlsEnabled(true);
            startEntryLocation();
            loadListener = () -> {
                if (current(request) && !authFailed) {
                    handler.removeCallbacksAndMessages(null);
                    mapProblem = false;
                    binding.mapStatus.setVisibility(View.GONE);
                    updateAreaSearchMovement();
                    renderData();
                }
            };
            ready.addOnLoadListener(loadListener);
            if (ready.isLoaded()) loadListener.onLoad();
        });
        handler.postDelayed(() -> {
            if (current(request) && !authFailed && (map == null || !map.isLoaded())) {
                mapProblem = true;
                showStatus(R.string.map_slow_title, R.string.map_error_body, true);
                renderData();
            }
        }, MAP_WAIT_MS);
    }

    private void hideKeyboard() {
        if (binding == null) return;
        ((InputMethodManager) requireContext().getSystemService(Context.INPUT_METHOD_SERVICE))
                .hideSoftInputFromWindow(binding.searchInput.getWindowToken(), 0);
        binding.searchInput.clearFocus();
    }

    /**
     * 지도의 지명(역·동네·건물 이름)도 화면 언어로 보여 준다. 네이버 지도는 한국어·영어·일본어·중국어(간체) 지명을 제공한다.
     * 지도를 만들 때와 유형·스타일을 다시 적용할 때 모두 같은 값을 써야 한국어로 되돌아가지 않는다.
     */
    private java.util.Locale mapLocale() {
        Context context = getContext(); // 스타일을 다 불러온 뒤 화면이 이미 떨어져 있을 수 있다
        return context == null ? java.util.Locale.KOREAN
                : kr.doggabi.masil.auth.AppLanguage.current(context).speechLocale();
    }

    /** A useful map remains available even when a published style is absent or unavailable. */
    private void applyBuiltInWayfinding(NaverMap ready) {
        ready.setCustomStyleId("");
        // Navi does not support the transit layer. Basic supports walking context and transit.
        ready.setMapType(NaverMap.MapType.Basic);
        ready.setNightModeEnabled(true);
        ready.setLocale(mapLocale());
        ready.setSymbolScale(1f);
        ready.setIndoorEnabled(false);
        ready.setLayerGroupEnabled(NaverMap.LAYER_GROUP_BUILDING, false);
        ready.setLayerGroupEnabled(NaverMap.LAYER_GROUP_TRANSIT, true);
    }

    private void applyWayfindingStyle(NaverMap ready, int request) {
        String styleId = BuildConfig.NAVER_MAP_STYLE_ID;
        if (styleId.isEmpty()) {
            if (BuildConfig.DEBUG) android.util.Log.d("MapWayfinding", "Built-in wayfinding labels enabled");
            return;
        }
        // The published team style controls category visibility. Keep built-in labels while loading.
        // Custom styles override map type/layers/night mode; configure their transit categories in the editor.
        ready.setCustomStyleId(styleId, new NaverMap.OnCustomStyleLoadCallback() {
            @Override public void onCustomStyleLoaded() {
                if (!current(request) || map != ready) return;
                ready.setLocale(mapLocale());
                ready.setSymbolScale(1f);
                if (BuildConfig.DEBUG) android.util.Log.d("MapWayfinding", "Published wayfinding style loaded; labels enabled");
            }
            @Override public void onCustomStyleLoadFailed(@NonNull Exception exception) {
                if (!current(request) || map != ready) return;
                applyBuiltInWayfinding(ready);
                if (BuildConfig.DEBUG) android.util.Log.w("MapWayfinding", "Published style unavailable; built-in wayfinding labels enabled");
                notice(R.string.map_region_labels_failed);
            }
        });
    }

    private void applySearchInput() {
        handler.removeCallbacks(applySearchInput);
        if (binding == null) return;
        String query = binding.searchInput.getText().toString();
        if (query.equals(model.selection.query)) return;
        model.selection.setQuery(query);
        updateAreaSearchMovement();
        renderData();
    }

    private void closeSearch() {
        cancelPlaceChange();
        model.selection.searchMode = false;
        model.selection.listMode = false;
        hideKeyboard();
        binding.searchInput.setText("");
        renderData();
    }

    private void showMapFilters() {
        applySearchInput();
        hideKeyboard();
        if (filterDialog != null) filterDialog.dismiss();
        kr.doggabi.masil.databinding.SheetMapFilterBinding sheet =
                kr.doggabi.masil.databinding.SheetMapFilterBinding.inflate(getLayoutInflater());
        int[] types = {R.id.filterAll, R.id.filterTombs, R.id.filterHistoric};
        sheet.filterTypes.check(types[model.selection.category]);
        sheet.filterNearby.setChecked(model.selection.nearby.isActive());
        boolean listMode = model.selection.listMode;
        sheet.listFilters.setVisibility(listMode ? View.VISIBLE : View.GONE);
        sheet.filterSort.check(model.selection.listSort == SiteListSort.DISTANCE
                ? R.id.filterSortDistance : R.id.filterSortAccuracy);
        sheet.filterCenter.check(model.selection.listCenter == SiteListSort.Center.USER
                ? R.id.filterCenterUser : R.id.filterCenterMap);
        kr.doggabi.masil.ui.SheetDialog dialog =
                new kr.doggabi.masil.ui.SheetDialog(requireContext());
        filterDialog = dialog;
        dialog.setContentView(sheet.getRoot());
        dialog.setOnDismissListener(d -> { if (filterDialog == dialog) filterDialog = null; });
        sheet.filterReset.setOnClickListener(v -> {
            sheet.filterTypes.check(R.id.filterAll);
            sheet.filterNearby.setChecked(false);
            sheet.filterSort.check(R.id.filterSortAccuracy);
            sheet.filterCenter.check(R.id.filterCenterMap);
        });
        sheet.filterApply.setOnClickListener(v -> {
            int checked = sheet.filterTypes.getCheckedChipId();
            int category = checked == R.id.filterTombs ? 1 : checked == R.id.filterHistoric ? 2 : 0;
            boolean nearby = sheet.filterNearby.isChecked();
            dialog.dismiss();
            if (listMode) {
                model.selection.listSort = sheet.filterSort.getCheckedChipId() == R.id.filterSortDistance
                        ? SiteListSort.DISTANCE : SiteListSort.ACCURACY;
                model.selection.listCenter = sheet.filterCenter.getCheckedChipId() == R.id.filterCenterUser
                        ? SiteListSort.Center.USER : SiteListSort.Center.MAP;
                binding.siteListScroll.scrollTo(0, 0);
            }
            boolean filtersChanged = category != model.selection.category || nearby != model.selection.nearby.isActive();
            if (pendingNearbyCategory != null) {
                pendingNearbyCategory = null;
                mapLocation.cancel();
            }
            if (!filtersChanged) {
                renderData();
                if (listMode && listNeedsLocation()) mapLocation.request();
                return;
            }
            if (nearby) {
                pendingNearbyCategory = category;
                renderData();
                mapLocation.request();
            } else {
                applyMapFilters(category, null);
                if (listMode && listNeedsLocation()) mapLocation.request();
            }
        });
        dialog.show();
        dialog.getBehavior().setState(com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED);
    }

    private void applyMapFilters(int category, android.location.Location center) {
        cancelPlaceChange();
        model.mapFocus.cancel();
        model.selection.areaSearch.clear();
        resetAreaSearchMovement();
        if (center == null) model.selection.nearby.clear();
        else model.selection.nearby.setCenter(center.getLatitude(), center.getLongitude());
        model.selection.category = category;
        lastNearbyEmpty = null;
        renderData();
    }

    private void updateNearbyNotice() {
        boolean nearby = model.selection.nearby.isActive();
        boolean area = model.selection.areaSearch.isActive();
        if (!nearby && !area) {
            lastNearbyEmpty = lastAreaEmpty = null;
            if (nearbyNotice != null) nearbyNotice.dismiss();
            nearbyNotice = null;
            return;
        }
        if (data == null || data.loading || data.response == null || isHidden()) return;
        boolean empty = visibleSites.isEmpty();
        if (model.selection.listMode && empty) {
            if (nearbyNotice != null) nearbyNotice.dismiss();
            return;
        }
        int message;
        if (nearby) {
            if (lastNearbyEmpty != null && lastNearbyEmpty == empty) return;
            lastNearbyEmpty = empty;
            message = empty ? R.string.map_filter_nearby_empty : R.string.map_filter_nearby_active;
        } else {
            if (!empty) { lastAreaEmpty = false; return; }
            if (Boolean.TRUE.equals(lastAreaEmpty)) return;
            lastAreaEmpty = true;
            message = R.string.map_search_area_empty;
        }
        if (nearbyNotice != null) nearbyNotice.dismiss();
        nearbyNotice = mapNotice(binding.getRoot(), message);
        nearbyNotice.setAnimationMode(Snackbar.ANIMATION_MODE_FADE);
        nearbyNotice.setAnchorView(binding.bottomNav);
        nearbyNotice.show();
    }

    private void resetAreaSearchMovement() {
        model.selection.searchMovement.reset();
        updateAreaSearchMovement();
    }

    private void updateAreaSearchMovement() {
        if (!model.selection.hasSearchQuery()) {
            model.selection.areaSearch.setPending(false);
            model.selection.searchMovement.reset();
            return;
        }
        if (map == null) return;
        CameraPosition camera = map.getCameraPosition();
        LatLngBounds bounds = map.getContentBounds();
        double lngSpan = bounds.getNorthEast().longitude - bounds.getSouthWest().longitude;
        if (lngSpan < 0) lngSpan += 360;
        model.selection.areaSearch.setPending(model.selection.searchMovement.observe(
                camera.target.latitude, camera.target.longitude, camera.zoom,
                bounds.getNorthEast().latitude - bounds.getSouthWest().latitude, lngSpan));
    }

    private void updateNorthCompass() {
        double angle = (360 - map.getCameraPosition().bearing) % 360;
        binding.north.setImageLevel((int) Math.round(angle / 360 * 10_000));
    }

    private void resetMapNorth() {
        if (map == null || authFailed || mapProblem) return;
        CameraPosition camera = map.getCameraPosition();
        if (Math.min(camera.bearing, 360 - camera.bearing) < .01 && camera.tilt < .01) {
            notice(R.string.map_north_already);
            return;
        }
        moveMapForAreaSearch(CameraUpdate.toCameraPosition(
                new CameraPosition(camera.target, camera.zoom, 0, 0)).animate(CameraAnimation.Easing, 300));
    }

    private void moveMapForAreaSearch(CameraUpdate update) {
        if (map == null || authFailed || mapProblem) return;
        model.mapFocus.cancel();
        model.selection.cameraFitted = true;
        model.selection.searchMovement.onUserMove();
        map.moveCamera(update);
    }

    private void searchThisArea() {
        if (!model.selection.hasSearchQuery() || map == null || cameraMoving || mapProblem || authFailed || !map.isLoaded()) return;
        cancelPlaceChange();
        model.mapFocus.cancel();
        hideKeyboard();
        updateMapPadding();
        LatLngBounds bounds = map.getContentBounds();
        model.selection.areaSearch.search(bounds.getSouthWest().latitude, bounds.getSouthWest().longitude,
                bounds.getNorthEast().latitude, bounds.getNorthEast().longitude);
        model.selection.cameraFitted = true;
        resetAreaSearchMovement();
        lastAreaEmpty = null;
        renderData();
        binding.getRoot().announceForAccessibility(getString(R.string.map_search_area_count, visibleSites.size()));
    }

    private void updateAreaSearchButton() {
        if (binding == null || model == null) return;
        boolean available = model.selection.hasSearchQuery() && map != null && map.isLoaded() && !authFailed && !mapProblem
                && !isHidden() && !cameraMoving && !model.selection.listMode && detailSiteId == null
                && overlayAllowsPreview && data != null && data.response != null;
        int bottom = binding.getRoot().getHeight() - Math.max(binding.bottomNav.getHeight(), narrationOverlayInset);
        if (binding.previewScroll.getVisibility() == View.VISIBLE) bottom = Math.min(bottom, binding.previewScroll.getTop());
        int top = topChromeHidden ? 0 : mapHeaderBottom();
        binding.searchThisArea.setVisibility(available && model.selection.areaSearch.isPending()
                && bottom - top >= dp(64) ? View.VISIBLE : View.GONE);
    }

    private void renderData() {
        if (binding == null || model == null) return;
        List<Site> all = data == null || data.response == null ? Collections.emptyList() : data.response.items;
        Site pendingPreview = model.mapFocus.takePreviewSite(all);
        if (pendingPreview != null) model.selection.candidateSiteId = pendingPreview.siteId;
        if (data != null && data.response != null) model.selection.reconcile(all);
        // Base markers stay discoverable when returning from a search in another region.
        mapSites = model.selection.nearby.filter(model.selection.filter(all, this::siteName), heritagePoints);
        visibleSites = model.selection.areaSearch.filter(mapSites, heritagePoints);
        boolean filtered = model.selection.category != 0 || model.selection.nearby.isActive()
                || (model.selection.listMode && (model.selection.listSort != SiteListSort.ACCURACY
                || model.selection.listCenter != SiteListSort.Center.MAP));
        binding.mapFilter.setImageTintList(android.content.res.ColorStateList.valueOf(
                androidx.core.content.ContextCompat.getColor(requireContext(), filtered ? R.color.accent_dokkaebi : R.color.text_primary)));
        binding.mapFilter.setContentDescription(getString(filtered ? R.string.map_filter_active : R.string.map_filter));
        boolean searching = model.selection.searchMode || !model.selection.query.isEmpty();
        binding.searchBack.setVisibility(searching ? View.VISIBLE : View.GONE);
        binding.searchIcon.setVisibility(searching ? View.GONE : View.VISIBLE);
        binding.clearSearch.setVisibility(binding.searchInput.getText().length() == 0 ? View.GONE : View.VISIBLE);
        binding.toggleList.setText(model.selection.listMode ? R.string.site_map_mode : R.string.site_list_mode);
        binding.resultBar.setVisibility(data != null && (!data.loading || data.response != null) ? View.VISIBLE : View.GONE);
        List<String> notices = new ArrayList<>();
        if (model.selection.listMode && listNeedsLocation()) notices.add(getString(
                locating ? R.string.map_location_loading : R.string.site_sort_user_location_needed));
        if (data != null && data.stale && data.fetchedAt != null) notices.add(getString(R.string.site_stale, dateFormat.format(data.fetchedAt)));
        if (data != null && data.error != null) notices.add(errorMessage(data));
        if (data != null && !data.loading && data.error != null && data.response == null)
            notices.add(getString(R.string.site_no_cache));
        if (data != null && data.cacheWriteFailed) notices.add(getString(R.string.site_cache_failed));
        binding.dataNotice.setText(android.text.TextUtils.join("\n", notices));
        binding.dataNotice.setVisibility(notices.isEmpty() ? View.GONE : View.VISIBLE);
        if (model.selection.listMode) setTopChromeHidden(false); // 목록 보기에서는 상단 막대가 늘 보여야 한다
        binding.siteListScroll.setVisibility(model.selection.listMode ? View.VISIBLE : View.GONE);
        binding.naverMapHost.setVisibility(model.selection.listMode ? View.INVISIBLE : View.VISIBLE);
        binding.mapControls.setVisibility(model.selection.listMode ? View.GONE : View.VISIBLE);
        if (model.selection.listMode) binding.mapStatus.setVisibility(View.GONE);
        else if (mapProblem) binding.mapStatus.setVisibility(View.VISIBLE);
        else if (map != null && map.isLoaded()) binding.mapStatus.setVisibility(View.GONE);
        binding.siteList.removeAllViews();
        if (model.selection.listMode) {
            SiteListSort sort = model.selection.listSort;
            SiteListSort.Center center = model.selection.listCenter;
            boolean searchEmpty = !model.selection.areaSearch.isActive() && !model.selection.nearby.isActive() && !model.selection.query.isEmpty() && visibleSites.isEmpty()
                    && data != null && !data.loading && data.response != null && !all.isEmpty();
            if (searchEmpty) {
                TextView header = (TextView) getLayoutInflater()
                        .inflate(R.layout.item_search_empty_header, binding.siteList, false);
                header.setText(getString(R.string.site_search_no_results, model.selection.query));
                binding.siteList.addView(header);
            }
            SiteListSort.Origin origin = sort == SiteListSort.DISTANCE ? listSortOrigin(center) : null;
            for (Site site : sort.ordered(visibleSites, model.selection.query, origin, this::siteName)) {
                ItemSiteFallbackBinding row = ItemSiteFallbackBinding.inflate(getLayoutInflater(), binding.siteList, false);
                row.name.setText(siteName(site)); row.persona.setText(SiteArtwork.subtitle(requireContext(), site));
                String address = SiteArtwork.displayAddress(requireContext(), site.siteId);
                if (origin != null) {
                    address = getString(R.string.site_list_address_distance, address, formatDistance(origin.distanceTo(site)));
                }
                row.category.setText(address); row.photo.setImageResource(SiteArtwork.photo(site.siteId));
                row.getRoot().setContentDescription(siteName(site) + ", " + SiteArtwork.subtitle(requireContext(), site) + ", " + address);
                row.getRoot().setOnClickListener(v -> onMapMarkerSelected(site.siteId));
                binding.siteList.addView(row.getRoot());
            }
        }
        boolean empty = data != null && !data.loading && visibleSites.isEmpty();
        boolean searchSuggestionsShown = !model.selection.areaSearch.isActive() && !model.selection.nearby.isActive() && model.selection.listMode && !model.selection.query.isEmpty()
                && data != null && !data.loading && data.response != null && !all.isEmpty();
        boolean nearbyEmpty = empty && !model.selection.listMode && (model.selection.nearby.isActive()
                || model.selection.areaSearch.isActive()) && data.response != null;
        updateNearbyNotice();
        binding.dataEmpty.setVisibility(empty && !nearbyEmpty && !searchSuggestionsShown && (model.selection.listMode || !mapProblem) ? View.VISIBLE : View.GONE);
        if (empty && !searchSuggestionsShown) binding.dataEmpty.setText(data.response == null ? errorMessage(data)
                : getString(all.isEmpty() ? R.string.site_empty : model.selection.nearby.isActive()
                        ? R.string.map_filter_nearby_empty : model.selection.areaSearch.isActive()
                        ? (model.selection.listMode ? R.string.map_area_list_empty : R.string.map_search_area_empty)
                        : R.string.site_no_results));
        Site selected = MapSelection.find(model.selection.listMode ? all : mapSites, model.selection.candidateSiteId);
        Site detailSite = MapSelection.find(all, detailSiteId);
        boolean detailVisible = detailSite != null && overlayAllowsPreview;
        boolean previewVisible = selected != null && !previewSuppressed && overlayAllowsPreview && !detailVisible
                && !model.selection.listMode;
        // 카드·상세는 올라오며 나타나고 내려가며 사라진다(ui/Motion). 밀어서 닫은 카드는 이미 내려갔으므로 바로 치운다.
        if (!previewVisible && binding.previewScroll.getTranslationY() != 0f)
            kr.doggabi.masil.ui.Motion.setVisibleNow(binding.previewScroll, false);
        else kr.doggabi.masil.ui.Motion.setVisible(binding.previewScroll, previewVisible, kr.doggabi.masil.ui.Motion.Kind.RISE);
        kr.doggabi.masil.ui.Motion.setVisible(binding.detail.getRoot(), detailVisible, kr.doggabi.masil.ui.Motion.Kind.SHEET);
        if (heritageMarkers != null) heritageMarkers.render(map, showHeritagePoints(), mapSites);
        updateHeritageAttribution();
        for (int i = 0; i < binding.getRoot().getChildCount(); i++) {
            View child = binding.getRoot().getChildAt(i);
            if (child != binding.detail.getRoot() && child != binding.bottomNav) child.setImportantForAccessibility(detailVisible
                    ? View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS : View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        }
        if (detailVisible) bindDetail(detailSite);
        if (previewBack != null) previewBack.setEnabled(!isHidden() && (previewVisible || detailVisible || model.selection.searchMode));
        if (selected != null) bindPreview(selected);
        updatePanelInsets();
        updateAreaSearchButton();
        if (!isHidden() && getActivity() instanceof NarrationActivity host) {
            host.updateFireTabGeometry(previewVisible || detailVisible
                    || model.selection.listMode || narrationOverlayInset > 0);
        }
        binding.getRoot().post(this::updateMapControls);
        if (map != null && !authFailed) {
            markers.render(map, mapSites, model.selection.candidateSiteId, heritagePoints, this::onMapMarkerSelected);
            int request = generation;
            binding.naverMapHost.post(() -> { if (current(request)) updateMapPadding(); });
            if (!all.isEmpty() && !model.selection.cameraFitted && !initialFitScheduled) {
                initialFitScheduled = true;
                binding.naverMapHost.post(() -> {
                    initialFitScheduled = false;
                    if (!current(request) || map == null || model.selection.cameraFitted) return;
                    List<LatLng> positions = new ArrayList<>();
                    for (Site site : all) {
                        SiteMapCoordinates.Position position = SiteMapCoordinates.resolve(site, heritagePoints);
                        positions.add(new LatLng(position.lat, position.lng));
                    }
                    if (positions.size() == 1) map.moveCamera(CameraUpdate.scrollAndZoomTo(positions.get(0), 15));
                    else map.moveCamera(CameraUpdate.fitBounds(LatLngBounds.from(positions), dp(44)));
                    model.selection.cameraFitted = true;
                });
            }
            scheduleMapFocus(all);
            highlightEntryMarkers();
        }
    }

    private void highlightEntryMarkers() {
        if (model.entryMarkersHighlighted || map == null || !map.isLoaded() || isHidden() || cameraMoving
                || model.selection.listMode || detailSiteId != null || !overlayAllowsPreview
                || !model.selection.cameraFitted) return;
        if (markers.highlightVisible(map, binding.naverMapHost.getWidth(), binding.naverMapHost.getHeight())) {
            model.entryMarkersHighlighted = true;
            handler.postDelayed(() -> {
                if (markers != null) markers.clearHighlight();
            }, 1800);
        }
    }

    private boolean listNeedsLocation() {
        return model.selection.listSort == SiteListSort.DISTANCE
                && model.selection.listCenter == SiteListSort.Center.USER && locationFix == null;
    }

    @Nullable
    private SiteListSort.Origin listSortOrigin(SiteListSort.Center centerChoice) {
        CameraPosition camera = map == null ? restoredCamera : map.getCameraPosition();
        LatLng center = (camera == null ? INITIAL_CAMERA : camera).target;
        SiteListSort.Origin user = locationFix == null ? null
                : new SiteListSort.Origin(locationFix.getLatitude(), locationFix.getLongitude());
        return centerChoice.origin(new SiteListSort.Origin(center.latitude, center.longitude), user);
    }

    private void browseFromCollection(String siteId) {
        if (!MapFocusRequest.isKnownSite(siteId)) return;
        model.mapFocus.cancel();
        cancelPlaceChange();
        cancelLocationStart();
        detailSiteId = null;
        if (!siteId.equals(model.selection.candidateSiteId)) {
            model.selection.candidateSiteId = null;
            selectedStorySiteId = null;
            selectedStoryId = null;
        }
        previewSuppressed = false;
        setTopChromeHidden(false);
        model.selection.listMode = false;
        model.selection.searchMode = false;
        model.selection.areaSearch.clear();
        resetAreaSearchMovement();
        model.selection.nearby.clear();
        pendingNearbyCategory = null;
        model.selection.query = "";
        model.selection.category = 0;
        binding.searchInput.setText("");
        model.selection.cameraFitted = true;
        model.mapFocus.requestPreview(siteId);
        if (getActivity() instanceof NarrationActivity) ((NarrationActivity) getActivity()).onMapCandidateSelected();
        hideKeyboard();
        renderData();
        binding.previewScroll.scrollTo(0, 0);
    }

    private void scheduleMapFocus(List<Site> all) {
        if (model.mapFocus.pendingSiteId() == null || mapProblem || !map.isLoaded()) return;
        Site target = model.mapFocus.resolve(all);
        if (target == null) {
            if (data != null && !data.loading && data.response != null) {
                model.mapFocus.cancel();
                notice(R.string.site_error);
            }
            return;
        }
        long ticket = model.mapFocus.ticket();
        if (scheduledMapFocus == ticket) return;
        scheduledMapFocus = ticket;
        int request = generation;
        androidx.core.view.OneShotPreDrawListener.add(binding.getRoot(), () -> {
            if (!current(request) || map == null || authFailed || mapProblem
                    || model.mapFocus.pendingSiteId() == null || model.mapFocus.ticket() != ticket) {
                if (scheduledMapFocus == ticket) scheduledMapFocus = -1;
                return;
            }
            updateMapPadding();
            SiteMapCoordinates.Position position = SiteMapCoordinates.resolve(target, heritagePoints);
            model.selection.searchMovement.reset();
            map.moveCamera(CameraUpdate.toCameraPosition(new CameraPosition(new LatLng(position.lat, position.lng), 16))
                    .animate(com.naver.maps.map.CameraAnimation.Easing, 350)
                    .finishCallback(() -> {
                        if (current(request)) {
                            model.mapFocus.consume(ticket);
                            if (scheduledMapFocus == ticket) scheduledMapFocus = -1;
                        }
                    })
                    .cancelCallback(() -> {
                        if (current(request) && scheduledMapFocus == ticket) scheduledMapFocus = -1;
                    }));
        });
    }

    private int paddingTop = -1, paddingRight = -1, paddingBottom = -1;
    private void updateMapPadding() {
        if (binding == null || map == null) return;
        boolean selected = binding.previewScroll.getVisibility() == View.VISIBLE;
        boolean landscape = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        int top = mapHeaderBottom();
        boolean horizontalControls = binding.mapControls instanceof android.widget.LinearLayout
                && ((android.widget.LinearLayout) binding.mapControls).getOrientation() == android.widget.LinearLayout.HORIZONTAL;
        if (horizontalControls && binding.mapControls.getVisibility() == View.VISIBLE)
            top += ((ViewGroup.MarginLayoutParams) binding.mapControls.getLayoutParams()).topMargin + dp(44);
        int right = selected && landscape ? dp(320) : dp(horizontalControls ? 16 : landscape ? 120 : 84);
        int overlayBottom = Math.max(0, narrationOverlayInset - binding.bottomNav.getHeight());
        int bottom = selected && !landscape ? binding.previewScroll.getHeight() : overlayBottom;
        bottom = Math.min(bottom, Math.max(0, binding.naverMapHost.getHeight() - top - dp(80)));
        top = Math.min(top, Math.max(0, binding.naverMapHost.getHeight() - bottom - dp(80)));
        if (top != paddingTop || right != paddingRight || bottom != paddingBottom) {
            paddingTop = top; paddingRight = right; paddingBottom = bottom;
            map.setContentPadding(0, top, right, bottom);
        }
    }

    /** 상단 검색·분류·결과 막대를 위로 밀어 숨기거나 다시 내린다. 지도 조작 버튼도 같은 거리만큼 함께 움직인다. */
    private void setTopChromeHidden(boolean hidden) {
        if (binding == null || topChromeHidden == hidden) return;
        topChromeHidden = hidden;
        if (hidden) hideKeyboard();
        float dy = hidden ? -mapHeaderBottom() : 0f;
        for (View v : new View[]{binding.mapHeader, binding.resultBar, binding.mapControls, binding.searchThisArea, binding.toggleList}) {
            v.animate().cancel();
            v.animate().translationY(dy).setDuration(260)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
        }
        updateAreaSearchButton();
    }

    private int mapHeaderBottom() {
        return binding.resultBar.getVisibility() == View.VISIBLE
                ? Math.max(binding.mapHeader.getBottom(), binding.resultBar.getBottom())
                : binding.mapHeader.getBottom();
    }

    private boolean showHeritagePoints() {
        return binding != null && model != null && map != null && !authFailed && !mapProblem
                && !model.selection.listMode && overlayAllowsPreview && detailSiteId == null
                && canReadHeritagePoints();
    }

    private boolean canReadHeritagePoints() {
        if (binding == null || model == null) return false;
        for (HeritagePoint point : heritagePoints)
            if (MapSelection.find(mapSites, point.siteId) != null) return true;
        return false;
    }

    private void updateHeritageAttribution() {
        if (binding == null) return;
        binding.heritageAttribution.setVisibility(showHeritagePoints()
                && map.getCameraPosition().zoom >= HeritagePointRenderer.MIN_ZOOM ? View.VISIBLE : View.GONE);
    }

    private void showHeritagePoint(HeritagePoint point) {
        if (!canReadHeritagePoints() || MapSelection.find(mapSites, point.siteId) == null) return;
        if (heritageDialog != null) heritageDialog.dismiss();
        kr.doggabi.masil.databinding.DialogHeritagePointBinding content =
                kr.doggabi.masil.databinding.DialogHeritagePointBinding.inflate(getLayoutInflater());
        content.description.setText(point.description);
        int photo = HeritagePointArtwork.photo(point.id);
        if (photo != 0) {
            content.photo.setImageResource(photo);
            content.photo.setContentDescription(point.name);
            content.photo.setVisibility(View.VISIBLE);
        } else {
            android.widget.LinearLayout.LayoutParams params = (android.widget.LinearLayout.LayoutParams) content.description.getLayoutParams();
            params.topMargin = 0;
            content.description.setLayoutParams(params);
        }
        heritageDialog = new MaterialAlertDialogBuilder(requireContext(), R.style.ThemeOverlay_Masil_MapDialog).setTitle(point.name)
                .setView(content.getRoot())
                .setPositiveButton(R.string.map_close, null).create();
        heritageDialog.show();
    }

    private void showHeritageSources() {
        String links = "<a href=\"https://www.openstreetmap.org/copyright\">© OpenStreetMap contributors · ODbL</a>";
        for (HeritagePoint point : heritagePoints) {
            Site site = MapSelection.find(mapSites, point.siteId);
            if (site == null) continue;
            links += "<br><br>" + android.text.TextUtils.htmlEncode(siteName(site) + " · " + point.name)
                    + " · <a href=\"" + point.coordinateSourceUrl + "\">" + getString(R.string.map_credit_location) + "</a>"
                    + " · <a href=\"" + point.descriptionSourceUrl + "\">" + getString(R.string.map_credit_guide) + "</a>";
        }
        links += "<br><br><a href=\"https://mediahub.seoul.go.kr/archives/1278554\">" + getString(R.string.map_credit_points_article) + "</a>";
        for (HeritagePoint point : heritagePoints) {
            String photo = HeritagePointArtwork.credit(requireContext(), point.id);
            if (!photo.isEmpty()) links += "<br><br>" + android.text.TextUtils.htmlEncode(point.name) + " " + photo;
        }
        links += "<br><br>" + getString(R.string.map_credit_photo_note);
        TextView credit = new TextView(requireContext());
        credit.setPadding(dp(24), dp(12), dp(24), dp(12));
        credit.setText(Html.fromHtml(links, Html.FROM_HTML_MODE_LEGACY));
        credit.setTextAppearance(R.style.MapDialogBody);
        credit.setMovementMethod(LinkMovementMethod.getInstance());
        androidx.core.widget.NestedScrollView scroll = new androidx.core.widget.NestedScrollView(requireContext());
        scroll.addView(credit);
        if (heritageDialog != null) heritageDialog.dismiss();
        heritageDialog = new MaterialAlertDialogBuilder(requireContext(), R.style.ThemeOverlay_Masil_MapDialog).setTitle(R.string.map_heritage_sources)
                .setView(scroll).setPositiveButton(R.string.map_close, null).create();
        heritageDialog.show();
    }

    /** Keep map controls and place cards above the actual player/sheet bounds. */
    public void setNarrationOverlayInset(int pixels, boolean allowPreview) {
        if (binding == null || (narrationOverlayInset == pixels && overlayAllowsPreview == allowPreview)) return;
        narrationOverlayInset = pixels;
        overlayAllowsPreview = allowPreview;
        renderData();
    }

    private void updateListButton() {
        boolean preview = binding.previewScroll.getVisibility() == View.VISIBLE;
        int bottom = binding.getRoot().getHeight() - Math.max(binding.bottomNav.getHeight(), narrationOverlayInset);
        if (preview) bottom = Math.min(bottom, binding.previewScroll.getTop());
        boolean show = detailSiteId == null && overlayAllowsPreview && bottom - mapHeaderBottom() >= dp(64);
        binding.toggleList.setVisibility(show ? View.VISIBLE : View.GONE);

    }

    private void updateMapControls() {
        if (binding == null || model == null || binding.getRoot().getHeight() == 0) return;
        updateAreaSearchButton();
        updateListButton();
        if (model.selection.listMode) { binding.mapControls.setVisibility(View.GONE); return; }
        int bottom = binding.getRoot().getHeight() - binding.bottomNav.getHeight();
        if (binding.previewScroll.getVisibility() == View.VISIBLE) bottom = Math.min(bottom, binding.previewScroll.getTop());
        if (narrationOverlayInset > 0) bottom = Math.min(bottom, binding.getRoot().getHeight() - narrationOverlayInset);
        androidx.constraintlayout.widget.ConstraintLayout.LayoutParams creditParams =
                (androidx.constraintlayout.widget.ConstraintLayout.LayoutParams) binding.heritageAttribution.getLayoutParams();
        int creditVisibleBottom = binding.getRoot().getHeight() - binding.bottomNav.getHeight();
        if (getResources().getConfiguration().orientation != Configuration.ORIENTATION_LANDSCAPE
                && binding.previewScroll.getVisibility() == View.VISIBLE)
            creditVisibleBottom = Math.min(creditVisibleBottom, binding.previewScroll.getTop());
        if (narrationOverlayInset > 0)
            creditVisibleBottom = Math.min(creditVisibleBottom, binding.getRoot().getHeight() - narrationOverlayInset);
        int creditBottom = Math.max(0, binding.getRoot().getHeight() - binding.bottomNav.getHeight() - creditVisibleBottom) + dp(30);
        if (creditParams.bottomMargin != creditBottom) {
            creditParams.bottomMargin = creditBottom;
            binding.heritageAttribution.setLayoutParams(creditParams);
        }
        int available = bottom - mapHeaderBottom() - dp(8);
        if (available < dp(44)) { binding.mapControls.setVisibility(View.GONE); return; }
        binding.mapControls.setVisibility(View.VISIBLE);
        if (!(binding.mapControls instanceof android.widget.LinearLayout)) return;
        android.widget.LinearLayout controls = (android.widget.LinearLayout) binding.mapControls;
        boolean horizontal = available < dp(208);
        int orientation = horizontal ? android.widget.LinearLayout.HORIZONTAL : android.widget.LinearLayout.VERTICAL;
        if (controls.getOrientation() != orientation) controls.setOrientation(orientation);
        ViewGroup.MarginLayoutParams outer = (ViewGroup.MarginLayoutParams) binding.mapControls.getLayoutParams();
        int width = horizontal ? ViewGroup.LayoutParams.WRAP_CONTENT : dp(44);
        int topMargin = dp(horizontal && (binding.searchThisArea.getVisibility() == View.VISIBLE
                || binding.toggleList.getVisibility() == View.VISIBLE) ? 64 : 8);
        if (outer.width != width || outer.topMargin != topMargin) {
            outer.width = width; outer.topMargin = topMargin;
            binding.mapControls.setLayoutParams(outer);
        }
        for (int i = 0; i < controls.getChildCount(); i++) {
            View child = controls.getChildAt(i);
            android.widget.LinearLayout.LayoutParams lp = (android.widget.LinearLayout.LayoutParams) child.getLayoutParams();
            int gap = i == controls.getChildCount() - 1 ? 0 : dp(8);
            int end = horizontal ? gap : 0, lower = horizontal ? 0 : gap;
            if (lp.getMarginEnd() != end || lp.bottomMargin != lower) {
                lp.setMarginEnd(end); lp.bottomMargin = lower; child.setLayoutParams(lp);
            }
        }
    }

    private void updatePanelInsets() {
        int overlap = Math.max(0, narrationOverlayInset - binding.bottomNav.getHeight());
        // Extend the preview surface behind the player while keeping its actions above it.
        View preview = binding.preview.getRoot();
        int previewPadding = dp(12) + (overlayAllowsPreview ? overlap : 0);
        if (preview.getPaddingBottom() != previewPadding) {
            preview.setPaddingRelative(preview.getPaddingStart(), preview.getPaddingTop(),
                    preview.getPaddingEnd(), previewPadding);
        }
        int margin = overlap > 0 ? overlap + dp(8) : 0;
        for (View panel : new View[]{binding.siteListScroll, binding.dataEmpty}) {
            ViewGroup.MarginLayoutParams params = (ViewGroup.MarginLayoutParams) panel.getLayoutParams();
            if (params.bottomMargin != margin) { params.bottomMargin = margin; panel.setLayoutParams(params); }
        }
    }

    private String errorMessage(SiteRepository.State state) {
        if (state == null) return getString(R.string.site_error);
        if (state.retryAtMillis > System.currentTimeMillis()) return getString(R.string.site_rate_limited, dateFormat.format(java.time.Instant.ofEpochMilli(state.retryAtMillis)));
        if ("INVALID_RESPONSE".equals(state.error)) return getString(R.string.site_invalid);
        if ("NOT_CONFIGURED".equals(state.error) || "CONFIGURATION_ERROR".equals(state.error)) return getString(R.string.site_not_ready);
        return getString(R.string.site_error);
    }

    private void onMapMarkerSelected(String id) {
        setTopChromeHidden(false);
        model.mapFocus.cancel();
        requestPlaceSelection(id);
    }

    private void requestPlaceSelection(String id) {
        cancelPlaceChange();
        boolean searchSelection = model.selection.searchMode;
        boolean suggestion = !model.selection.areaSearch.isActive() && !model.selection.nearby.isActive() && model.selection.listMode
                && visibleSites.isEmpty() && !model.selection.query.isEmpty();
        boolean fromMap = !model.selection.listMode;
        List<Site> selectable = suggestion && data != null && data.response != null
                ? data.response.items : fromMap ? mapSites : visibleSites;
        if (!model.selection.stage(selectable, id)) return;
        long ticket = model.selection.pendingTicket();
        boolean changed = model.selection.candidateSiteId != null && !id.equals(model.selection.candidateSiteId);
        // #179: 다른 장소를 골라도 진행 중인 해설·청취·대화를 유지하므로 확인 창 없이 바로 바꾼다.
        if (!model.selection.commitStaged(selectable, ticket)) return;
        if (changed) { selectedStorySiteId = null; selectedStoryId = null; }
        if (suggestion) {
            model.selection.category = 0;
            binding.searchInput.setText("");
        }
        // 목록에서 고르면 목록을 닫고 지도에서 하단 패널을 보여 준다. 목록과 하단 패널은 함께 뜨지 않는다.
        if (searchSelection || model.selection.listMode) {
            model.selection.searchMode = false;
            model.selection.listMode = false;
            model.selection.cameraFitted = true;
            model.mapFocus.request(id);
        }
        applyPlaceSelection();
    }

    private void cancelPlaceChange() {
        if (model != null) model.selection.cancelStaged();
    }

    private void applyPlaceSelection() {
        previewSuppressed = false;
        if (requireActivity() instanceof NarrationActivity) ((NarrationActivity) requireActivity()).onMapCandidateSelected();
        hideKeyboard(); renderData(); binding.previewScroll.scrollTo(0, 0);
    }

    private void bindPreview(Site site) {
        binding.preview.distance.setText(distanceLabel(site));
        binding.preview.distance.setOnClickListener(v -> mapLocation.request());
        binding.preview.distance.setEnabled(!locating);
        binding.preview.name.setText(siteName(site)); binding.preview.category.setText(SiteArtwork.subtitle(requireContext(), site));
        binding.preview.persona.setText(personaName(site));
        binding.preview.persona.setContentDescription(getString(R.string.site_storyteller, personaName(site)));
        binding.preview.photo.setImageResource(SiteArtwork.photo(site.siteId));
        bookmarks.bind(binding.preview.save, site.siteId, siteName(site));
        binding.preview.details.setOnClickListener(v -> openDetail(site.siteId));
        binding.preview.directions.setOnClickListener(v -> openDirections(site));
        binding.preview.photo.setOnClickListener(v -> showPhotoCredit(site));
        binding.preview.closePreview.setOnClickListener(v -> dismissPreview());

    }

    /** 장소 미리보기 카드만 닫는다(닫기 버튼·아래로 밀기). 선택한 장소는 그대로 둔다. */
    private void dismissPreview() {
        previewSuppressed = true;
        hideKeyboard();
        renderData();
    }

    public void showVisitDetails(String siteId) {
        if (binding != null) openDetail(siteId);
    }

    private void openDetail(String siteId) {
        model.mapFocus.cancel();
        if (siteId == null) { notice(R.string.map_select_for_narration); return; }
        List<Site> all = data == null || data.response == null ? Collections.emptyList() : data.response.items;
        if (MapSelection.find(all, siteId) == null) { notice(R.string.site_error); return; }
        hideKeyboard();
        if (requireActivity() instanceof NarrationActivity) ((NarrationActivity) requireActivity()).onPlaceDetailOpened();
        detailSiteId = siteId;
        renderData();
        binding.detail.detailScroll.scrollTo(0, 0);
        binding.detail.detailBack.requestFocus();
        showFirstDetailGuide();
    }

    private void showFirstDetailGuide() {
        android.content.SharedPreferences prefs = requireContext().getSharedPreferences(
                "map_guides", android.content.Context.MODE_PRIVATE);
        if (prefs.getBoolean("on_site_guide_seen", false)) return;
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext())
                .setMessage(R.string.narration_on_site_intro)
                .setPositiveButton(android.R.string.ok, (dialog, which) -> { })
                .show();
        prefs.edit().putBoolean("on_site_guide_seen", true).apply();
    }

    /**
     * 해설 플레이어에서 뒤로 왔을 때 해설을 열었던 장소 상세를 보여준다.
     * 해설은 상세를 열어 둔 채 그 위에 뜨므로, 상세가 열려 있으면 플레이어만 내려 같은 스크롤 위치가 그대로 보인다.
     */
    public boolean returnToDetail(String siteId) {
        if (binding == null) return false;
        if (siteId.equals(detailSiteId)) {
            if (requireActivity() instanceof NarrationActivity) ((NarrationActivity) requireActivity()).onPlaceDetailOpened();
            return true;
        }
        List<Site> all = data == null || data.response == null ? Collections.emptyList() : data.response.items;
        if (MapSelection.find(all, siteId) == null) return false;
        openDetail(siteId);
        return true;
    }

    /**
     * 하단 '지도' 탭: 목록·상세·미리보기 카드를 닫고 메인 지도 화면으로 돌아간다. 듣던 해설은 미니 플레이어로 계속된다.
     * 선택한 장소는 지우지 않아 도깨비불 탭으로 바로 열 수 있다(카드만 닫기 버튼과 같이 숨긴다).
     */
    public void showMainMap() {
        model.mapFocus.cancel();
        hideKeyboard();
        model.selection.listMode = false;
        if (detailSiteId != null) closeDetail();
        previewSuppressed = true;
        renderData();
    }

    private void closeDetail() {
        cancelLocationStart();
        detailSiteId = null;
        previewSuppressed = false;
        renderData();
        if (requireActivity() instanceof NarrationActivity) ((NarrationActivity) requireActivity()).onPlaceDetailClosed();
    }

    private void showVisitingInfo(String siteId, boolean fee) {
        Site site = MapSelection.find(data == null || data.response == null ? Collections.emptyList() : data.response.items, siteId);
        SiteVisitingInfo info = site != null && site.visitingInfo != null ? site.visitingInfo : visitingInfo.get(siteId);
        if (binding == null || info == null) return;
        if (visitingDialog != null) visitingDialog.dismiss();
        kr.doggabi.masil.databinding.SheetSiteVisitingInfoBinding sheet =
                kr.doggabi.masil.databinding.SheetSiteVisitingInfoBinding.inflate(getLayoutInflater());
        sheet.visitingTitle.setText(getString(fee ? R.string.site_visiting_fee_title : R.string.site_visiting_hours_title,
                kr.doggabi.masil.site.SiteNames.site(requireContext(), info.siteId, info.name)));
        try { VisitingInfoRenderer.render(sheet.visitingBody, info, fee,
                java.time.LocalDate.now(ZoneId.of("Asia/Seoul")).getMonthValue()); }
        catch (org.json.JSONException error) { notice(R.string.site_visiting_unavailable); return; }
        String source = kr.doggabi.masil.site.LocalizedContent.phrase(requireContext(), fee ? info.feeSourceTitle : info.hoursSourceTitle);
        if (site == null || site.visitingInfo == null) source = getString(R.string.site_visiting_bundled, source);
        sheet.visitingSource.setText(getString(R.string.site_visiting_checked, source, info.checkedAt));
        kr.doggabi.masil.ui.SheetDialog dialog =
                new kr.doggabi.masil.ui.SheetDialog(requireContext());
        visitingDialog = dialog;
        dialog.setContentView(sheet.getRoot());
        dialog.setOnDismissListener(d -> { if (visitingDialog == dialog) visitingDialog = null; });
        sheet.visitingClose.setOnClickListener(v -> dialog.dismiss());
        sheet.visitingOfficial.setOnClickListener(v -> {
            try { startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(fee ? info.feeSourceUrl : info.hoursSourceUrl))); }
            catch (android.content.ActivityNotFoundException | SecurityException error) {
                mapNotice(sheet.getRoot(), R.string.site_visiting_link_failed).show();
            }
        });
        dialog.show();
        dialog.getBehavior().setState(com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED);
    }

    private void openDirections(Site site) {
        startActivity(SiteDirectionsActivity.intent(requireContext(), site));
    }

    private void bindDetail(Site site) {
        binding.detail.detailDistance.setText(distanceLabel(site));
        binding.detail.detailDistance.setOnClickListener(v -> mapLocation.request());
        binding.detail.detailDistance.setEnabled(!locating);
        if (!locating && locationFix != null) {
            String summary = getString(R.string.site_distance_walk_summary, distanceLabel(site),
                    RouteDuration.fromMinutes(requireContext(), WalkingEstimate.minutes(distanceMeters(site))));
            binding.detail.detailDistance.setText(summary);
            binding.detail.detailDistance.setContentDescription(getString(R.string.site_distance_walk_accessibility, summary));
        } else binding.detail.detailDistance.setContentDescription(distanceLabel(site));
        boolean ready = site.story != null && site.story.hasBundledAudio(site.siteId);
        detailBasicStoryId = ready ? site.story.storyId : null;
        binding.detail.detailPhoto.setImageResource(SiteArtwork.photo(site.siteId));
        binding.detail.detailName.setText(siteName(site));
        binding.detail.detailAppBarTitle.setText(siteName(site));
        binding.detail.detailSubtitle.setText(SiteArtwork.detailSubtitle(requireContext(), site));
        SiteVisitingInfo info = site.visitingInfo != null ? site.visitingInfo : visitingInfo.get(site.siteId);
        binding.detail.detailHours.setEnabled(info != null);
        binding.detail.detailFee.setEnabled(info != null);
        if (info != null) {
            int month = java.time.LocalDate.now(ZoneId.of("Asia/Seoul")).getMonthValue();
            binding.detail.detailHours.setText(VisitingInfoText.compactHours(requireContext(), info, month));
            binding.detail.detailHours.setContentDescription(getString(R.string.site_visiting_hours_accessibility,
                    VisitingInfoText.compactHours(requireContext(), info, month)));
            binding.detail.detailFee.setText(VisitingInfoText.feeSummary(requireContext(), info));
            binding.detail.detailFee.setContentDescription(getString(R.string.site_visiting_fee_accessibility, VisitingInfoText.feeSummary(requireContext(), info)));
        } else {
            binding.detail.detailHours.setText(R.string.site_visiting_unavailable);
            binding.detail.detailFee.setText(R.string.site_visiting_unavailable);
        }
        binding.detail.detailHours.setOnClickListener(v -> showVisitingInfo(site.siteId, false));
        binding.detail.detailFee.setOnClickListener(v -> showVisitingInfo(site.siteId, true));
        binding.detail.detailChapterTitle.setText(site.story != null
                ? kr.doggabi.masil.site.LocalizedContent.phrase(requireContext(), site.story.title) : getString(R.string.site_story_pending));
        // 기본 해설은 장소마다 하나라 따로 고르지 않아도 된다. 카드를 누르면 바로 해설 화면으로 간다(아래 고정 '해설 시작하기'는 2026-11-24에 뺐다).
        binding.detail.detailStoryHint.setVisibility(View.GONE);
        binding.detail.detailChapterNumber.setVisibility(ready ? View.VISIBLE : View.GONE);
        binding.detail.detailChapter.setEnabled(ready);
        binding.detail.detailChapter.setAlpha(ready ? 1f : .6f);
        bookmarks.bind(binding.detail.detailSave, site.siteId, siteName(site));
        binding.detail.detailPhotoCredit.setOnClickListener(v -> showPhotoCredit(site));
        binding.detail.detailChapter.setOnClickListener(v -> {
            NarrationViewModel.TopicPlayback playback = narration == null ? null : narration.topicPlayback().getValue();
            if (playback != null && detailBasicStoryId != null && detailBasicStoryId.equals(playback.currentId)
                    && playback.state == NarrationPlayer.State.PLAYING) {
                narration.player.pause();
                return;
            }
            selectBasicStory(site);
            renderBasicStory(playback);
            openNarration(site.siteId);
        });
        bindTopics(site.siteId, ready);
    }

    // --- 정릉의 역사, 골라 듣기 ---

    private void bindTopics(String siteId, boolean ready) {
        List<NarrationTopic> topics = narration == null || !ready
                ? Collections.emptyList() : narration.catalog.forSite(siteId);
        binding.detail.detailTopics.setVisibility(topics.isEmpty() ? View.GONE : View.VISIBLE);
        Site titleSite = MapSelection.find(data == null || data.response == null ? Collections.emptyList() : data.response.items, siteId);
        binding.detail.detailTopicsTitle.setText(getString(R.string.topic_section_title_site, titleSite != null ? siteName(titleSite) : ""));
        StoryContent content = StoryContent.forSite(siteId);
        detailListeningBundle = content == null ? null
                : ListeningBundle.load(requireContext(), content.storyId);
        binding.detail.detailBundleProgress.setVisibility(detailListeningBundle == null ? View.GONE : View.VISIBLE);
        if (!siteId.equals(topicSiteId) || topicCards.size() != topics.size()) {
            binding.detail.detailTopicList.removeAllViews();
            topicCards.clear();
            LayoutInflater inflater = LayoutInflater.from(requireContext());
            for (NarrationTopic topic : topics) {
                View card = inflater.inflate(R.layout.item_topic_card, binding.detail.detailTopicList, false);
                card.setTag(topic);
                ((TextView) card.findViewById(R.id.topicNumber)).setText(String.valueOf(topic.displayOrder));
                ((TextView) card.findViewById(R.id.topicTitle)).setText(topic.title);
                ((TextView) card.findViewById(R.id.topicCategory)).setText(topic.category);
                card.setOnClickListener(v -> onTopicClicked(topic));
                binding.detail.detailTopicList.addView(card);
                topicCards.add(card);
            }
            topicSiteId = siteId;
        }
        renderTopics(narration == null ? null : narration.topicPlayback().getValue());
    }

    private void onTopicClicked(NarrationTopic topic) {
        if (!topic.hasAudio()) {
            notice(R.string.topic_audio_pending);
            return;
        }
        NarrationViewModel.TopicPlayback now = narration.topicPlayback().getValue();
        if (now != null && topic.narrationId.equals(now.currentId) && now.state == NarrationPlayer.State.PLAYING) {
            // 재생 중인 카드를 다시 누르면 상세에 머문 채 일시정지한다.
            narration.player.pause();
            return;
        }
        hideKeyboard();
        // 기본 해설과 같이 상세·목록은 그대로 두고 플레이어를 그 위에 띄운다.
        ((NarrationActivity) requireActivity()).startTopic(topic.narrationId);
    }

    private void renderTopics(@Nullable NarrationViewModel.TopicPlayback playback) {
        if (binding == null) return;
        renderBasicStory(playback);
        if (detailListeningBundle != null) {
            binding.detail.detailBundleProgress.setText(getString(R.string.collection_bundle_progress,
                    CollectionHooks.percent(requireContext(), detailListeningBundle.storyId),
                    detailListeningBundle.trackCount() - 1));
        }

        for (View card : topicCards) {
            NarrationTopic topic = (NarrationTopic) card.getTag();
            boolean selected = playback != null && topic.narrationId.equals(playback.currentId);
            boolean completed = playback != null && playback.completed.contains(topic.narrationId);
            NarrationPlayer.State state = selected ? playback.state : NarrationPlayer.State.IDLE;
            boolean playing = state == NarrationPlayer.State.PLAYING;
            card.setBackgroundResource(selected ? R.drawable.topic_card_selected : R.drawable.site_story_background);

            long duration = selected && playback.durationMs > 0 ? playback.durationMs : topic.durationMs;
            String length = trackLength(duration);
            String status = topic.hasAudio()
                    ? trackStatus(state, completed, playback != null && playback.started.contains(topic.narrationId))
                    : getString(R.string.topic_pending_badge);
            TextView meta = card.findViewById(R.id.topicMeta);
            meta.setText(status.isEmpty() ? length : length + " · " + status);
            meta.setTextColor(requireContext().getColor(selected || !topic.hasAudio() ? R.color.accent_dokkaebi : R.color.text_soft));

            android.widget.ImageView icon = card.findViewById(R.id.topicPlay);
            icon.setImageResource(playing ? R.drawable.ic_pause_small : R.drawable.ic_play_small);
            icon.setAlpha(topic.hasAudio() ? 1f : .35f);
            card.setContentDescription(topic.displayOrder + ". " + topic.title + ", " + topic.category + ", " + meta.getText() + ". "
                    + getString(playing ? R.string.topic_pause : R.string.topic_play, topic.title));

            com.google.android.material.progressindicator.LinearProgressIndicator progress = card.findViewById(R.id.topicProgress);
            boolean showProgress = selected && playback.durationMs > 0 && (playing
                    || state == NarrationPlayer.State.PAUSED || state == NarrationPlayer.State.COMPLETED);
            progress.setVisibility(showProgress ? View.VISIBLE : View.GONE);
            if (showProgress) {
                progress.setMax((int) playback.durationMs);
                progress.setProgress((int) playback.positionMs);
            }
        }
    }

    private void renderBasicStory(@Nullable NarrationViewModel.TopicPlayback playback) {
        if (detailBasicStoryId == null) {
            binding.detail.detailChapterMeta.setText(R.string.map_narration_not_ready);
            binding.detail.detailChapterMeta.setVisibility(View.VISIBLE);
            binding.detail.detailChapterPlaybackMeta.setVisibility(View.GONE);
            binding.detail.detailChapterProgress.setVisibility(View.GONE);
            binding.detail.detailChapter.setBackgroundResource(R.drawable.site_story_background);
            binding.detail.detailChapterIcon.setImageResource(R.drawable.ic_play_small);
            return;
        }
        boolean current = playback != null && detailBasicStoryId.equals(playback.currentId);
        NarrationPlayer.State state = current ? playback.state : NarrationPlayer.State.IDLE;
        boolean active = state == NarrationPlayer.State.PLAYING || state == NarrationPlayer.State.PAUSED
                || state == NarrationPlayer.State.COMPLETED;
        boolean selected = active || (detailBasicStoryId.equals(selectedStoryId)
                && (current || playback == null || !isTopicForBoundSite(playback.currentId)));
        ListeningBundle.Track track = detailListeningBundle == null ? null : detailListeningBundle.track(detailBasicStoryId);
        long duration = current && playback.durationMs > 0 ? playback.durationMs : track == null ? 0 : track.durationMs;
        String status = trackStatus(state, playback != null && playback.completed.contains(detailBasicStoryId),
                playback != null && playback.started.contains(detailBasicStoryId));
        // 카드 아래 한 줄 안내는 빼고 길이·상태만 보인다(2026-11-24).
        binding.detail.detailChapterMeta.setVisibility(View.GONE);
        String playbackMeta = duration == 0 ? status
                : status.isEmpty() ? trackLength(duration) : trackLength(duration) + " · " + status;
        binding.detail.detailChapterPlaybackMeta.setText(playbackMeta);
        binding.detail.detailChapterPlaybackMeta.setVisibility(playbackMeta.isEmpty() ? View.GONE : View.VISIBLE);
        binding.detail.detailChapter.setBackgroundResource(selected ? R.drawable.topic_card_selected : R.drawable.site_story_background);
        binding.detail.detailChapter.setSelected(selected);
        binding.detail.detailChapterIcon.setImageResource(state == NarrationPlayer.State.PLAYING
                ? R.drawable.ic_pause_small : R.drawable.ic_play_small);
        binding.detail.detailChapterProgress.setVisibility(active && duration > 0 ? View.VISIBLE : View.GONE);
        if (active && duration > 0) {
            binding.detail.detailChapterProgress.setMax((int) duration);
            binding.detail.detailChapterProgress.setProgress((int) playback.positionMs);
        }
    }

    private boolean isTopicForBoundSite(String trackId) {
        NarrationTopic topic = narration.catalog.find(trackId);
        return topic != null && topic.siteId.equals(topicSiteId);
    }

    private String trackLength(long durationMs) {
        long seconds = Math.round(durationMs / 1000.0);
        return getString(R.string.topic_duration, seconds / 60, seconds % 60);
    }

    private String trackStatus(NarrationPlayer.State state, boolean completed, boolean started) {
        if (state == NarrationPlayer.State.PLAYING) return getString(R.string.topic_state_playing);
        if (completed || state == NarrationPlayer.State.COMPLETED) return getString(R.string.topic_state_completed);
        if (started) return getString(R.string.topic_state_resume);
        if (state == NarrationPlayer.State.LOADING) return getString(R.string.topic_state_loading);
        return "";
    }

    /** 화면 언어에 맞는 장소·인물 이름. 서버는 한국어 이름만 준다. */
    private String siteName(Site site) {
        return kr.doggabi.masil.site.SiteNames.site(requireContext(), site.siteId, site.name);
    }

    private String personaName(Site site) {
        return kr.doggabi.masil.site.SiteNames.persona(requireContext(), site.siteId, site.persona);
    }

    private float distanceMeters(Site site) {
        float[] result = new float[1];
        SiteVisitLocation target = SiteVisitLocation.resolve(site);
        android.location.Location.distanceBetween(locationFix.getLatitude(), locationFix.getLongitude(), target.lat, target.lng, result);
        return result[0];
    }

    private String distanceLabel(Site site) {
        if (locating) return getString(R.string.map_location_loading);
        if (locationFix == null) return getString(R.string.site_distance_unconfirmed);
        return formatDistance(distanceMeters(site));
    }

    private String formatDistance(double meters) {
        return meters < 1000 ? getString(R.string.site_distance_m, Math.round(meters))
                : getString(R.string.site_distance_km, meters / 1000);
    }

    private void showPhotoCredit(Site site) {
        TextView credit = new TextView(requireContext()); credit.setPadding(dp(24), dp(12), dp(24), dp(12));
        credit.setText(Html.fromHtml(SiteArtwork.credit(requireContext(), site.siteId), Html.FROM_HTML_MODE_LEGACY));
        credit.setTextAppearance(R.style.MapDialogBody);
        credit.setMovementMethod(LinkMovementMethod.getInstance());
        new MaterialAlertDialogBuilder(requireContext(), R.style.ThemeOverlay_Masil_MapDialog).setTitle(R.string.site_photo_credit_dialog).setView(credit)
                .setPositiveButton(R.string.map_close, null).show();
    }

    private void selectBasicStory(Site site) {
        selectedStorySiteId = site.siteId;
        selectedStoryId = site.story.storyId;
    }

    /** Candidate selection alone never starts playback or supplies AI location proof. */
    private void openNarration(String siteId) {
        if (siteId == null) {
            notice(R.string.map_select_for_narration);
        } else {
            Site site = MapSelection.find(data == null || data.response == null ? Collections.emptyList() : data.response.items, siteId);
            kr.doggabi.masil.site.StoryContent content = kr.doggabi.masil.site.StoryContent.fromSite(site);
            if (content == null) { notice(R.string.map_narration_not_ready); return; }
            // 이 장소의 기본 해설을 아직 고르지 않았으면 그대로 고른 것으로 보고 바로 해설 화면을 연다.
            if (!siteId.equals(selectedStorySiteId) || !content.storyId.equals(selectedStoryId)) {
                selectBasicStory(site);
                if (binding != null && siteId.equals(detailSiteId)) bindDetail(site);
            }
            hideKeyboard();
            // Keep detail/list/query intact while permission is pending and behind the player.
            if (requireActivity() instanceof NarrationActivity) {
                ((NarrationActivity) requireActivity()).startNarration(content);
            }
        }
    }

    private void cancelLocationStart() {
        if (getActivity() instanceof NarrationActivity) ((NarrationActivity) getActivity()).cancelLocationStart();
    }

    private boolean current(int request) { return binding != null && request == generation; }
    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    private void controlsEnabled(boolean enabled) {
        View[] controls = {binding.zoomIn, binding.zoomOut, binding.north};
        for (View control : controls) {
            control.setEnabled(enabled);
            control.setAlpha(enabled ? 1f : .45f);
        }
    }

    private void showStatus(int title, int body, boolean retry) {
        binding.mapStatus.setVisibility(View.VISIBLE);
        binding.statusTitle.setText(title);
        binding.statusBody.setText(body);
        binding.retryMap.setVisibility(retry ? View.VISIBLE : View.GONE);
    }

    private Snackbar mapNotice(View anchor, int message) {
        return Snackbar.make(anchor, message, Snackbar.LENGTH_SHORT)
                .setBackgroundTint(requireContext().getColor(R.color.bg_surface))
                .setTextColor(requireContext().getColor(R.color.text_primary))
                .setActionTextColor(requireContext().getColor(R.color.accent_dokkaebi));
    }

    private void notice(int message) {
        mapNotice(binding.getRoot(), message).setAnchorView(binding.bottomNav).show();
    }

    private void releaseListeners() {
        handler.removeCallbacksAndMessages(null);
        if (map != null) {
            if (loadListener != null) map.removeOnLoadListener(loadListener);
            if (heritageCameraListener != null) map.removeOnCameraChangeListener(heritageCameraListener);
            if (areaCameraIdleListener != null) map.removeOnCameraIdleListener(areaCameraIdleListener);
            map.setOnMapClickListener(null);
        }
        if (sdk != null && sdk.getOnAuthFailedListener() == authListener) sdk.setOnAuthFailedListener(null);
        loadListener = null;
        heritageCameraListener = null;
        areaCameraIdleListener = null;
        authListener = null;
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        outState.putString("pendingMapFocus", model.mapFocus.pendingSiteId());
        outState.putBoolean("pendingMapPreview", model.mapFocus.hasPendingPreview());
        outState.putString("selectedStorySiteId", selectedStorySiteId);
        outState.putString("selectedStoryId", selectedStoryId);
        outState.putBoolean("previewSuppressed", previewSuppressed);
        outState.putString("detailSiteId", detailSiteId);
        outState.putInt(STATE_CATEGORY, model.selection.category);
        outState.putString("query", binding == null ? model.selection.query : binding.searchInput.getText().toString());
        outState.putString("candidate", model.selection.candidateSiteId);
        outState.putBoolean("listMode", model.selection.listMode);
        outState.putString("listSort", model.selection.listSort.name());
        outState.putString("listCenter", model.selection.listCenter.name());
        outState.putBoolean("searchMode", model.selection.searchMode);
        outState.putBoolean("cameraFitted", model.selection.cameraFitted);
        outState.putDoubleArray("searchArea", model.selection.areaSearch.savedBounds());
        outState.putBoolean("searchAreaPending", model.selection.areaSearch.isPending());
        CameraPosition camera = map == null ? restoredCamera : map.getCameraPosition();
        if (camera != null) outState.putDoubleArray("camera", new double[]{camera.target.latitude, camera.target.longitude, camera.zoom, camera.tilt, camera.bearing});
        super.onSaveInstanceState(outState);
    }

    @Override public void onHiddenChanged(boolean hidden) {
        super.onHiddenChanged(hidden);
        if (binding != null) renderData();
        if (!hidden) startEntryLocation();
        updateDeviceHeading();
    }

    public void clearTransientMapState() {
        pendingNearbyCategory = null;
        mapLocation.cancel();
        if (model != null && !requireActivity().isChangingConfigurations()) model.selection.nearby.clear();
        locationFix = null;
        updateDeviceHeading();
        if (model != null) model.entryLocationAttempted = false;
        if (map != null) map.getLocationOverlay().setVisible(false);
        if (binding != null) renderData();
        cancelPlaceChange();
    }

    @Override
    public void onStop() {
        clearTransientMapState();
        bookmarks.stop();
        super.onStop();
    }

    @Override
    public void onDestroyView() {
        handler.removeCallbacks(applySearchInput);
        if (binding != null) model.selection.setQuery(binding.searchInput.getText().toString());
        bookmarks.clearViews();
        if (visitingDialog != null) visitingDialog.dismiss();
        visitingDialog = null;
        if (nearbyNotice != null) nearbyNotice.dismiss();
        nearbyNotice = null;
        if (filterDialog != null) filterDialog.dismiss();
        filterDialog = null;
        cancelPlaceChange();
        cancelLocationStart();
        generation++;
        scheduledMapFocus = -1;
        initialFitScheduled = false;
        if (map != null) restoredCamera = map.getCameraPosition();
        if (markers != null) markers.clear();
        if (heritageMarkers != null) heritageMarkers.clear();
        if (heritageDialog != null) heritageDialog.dismiss();
        heritageDialog = null;
        heritageMarkers = null;
        markers = null;
        releaseListeners();
        map = null;
        sdk = null;
        topChromeHidden = false; // 새 화면은 상단 UI가 보이는 상태로 시작한다
        binding = null;
        super.onDestroyView();
    }
}
