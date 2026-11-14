package kr.doggabi.masil.map;

import android.content.Intent;
import android.graphics.Typeface;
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
import kr.doggabi.masil.databinding.ItemSiteFallbackBinding;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;
import com.naver.maps.geometry.LatLng;
import com.naver.maps.map.CameraPosition;
import com.naver.maps.map.CameraUpdate;
import com.naver.maps.map.MapFragment;
import com.naver.maps.map.NaverMap;
import com.naver.maps.map.NaverMapOptions;
import com.naver.maps.map.NaverMapSdk;

import kr.doggabi.masil.HomeActivity;
import kr.doggabi.masil.BuildConfig;
import kr.doggabi.masil.R;
import kr.doggabi.masil.auth.AuthSession;
import kr.doggabi.masil.auth.StartActivity;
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
    private final Handler handler = new Handler(Looper.getMainLooper());
    private int generation;
    private MapViewModel model;
    private SiteMarkerRenderer markers;
    private HeritagePointRenderer heritageMarkers;
    private List<HeritagePoint> heritagePoints = Collections.emptyList();
    private androidx.appcompat.app.AlertDialog heritageDialog;
    private SiteRepository.State data;
    private List<Site> visibleSites = Collections.emptyList();
    private CameraPosition restoredCamera;
    private boolean mapProblem, initialFitScheduled;
    private OnBackPressedCallback previewBack;
    private final DateTimeFormatter dateFormat = DateTimeFormatter.ofPattern("MM.dd HH:mm").withZone(ZoneId.systemDefault());
    private boolean authFailed;
    private boolean previewSuppressed, overlayAllowsPreview = true;
    private int narrationOverlayInset;
    private String detailSiteId;
    /** 해설 화면(NarrationActivity) 안에 있을 때만 있는 재생 상태. 주제 카드가 쓴다. */
    private NarrationViewModel narration;
    private final List<View> topicCards = new ArrayList<>();
    private String topicSiteId;
    private androidx.appcompat.app.AlertDialog placeChangeDialog;
    private boolean collectionPlaceChangePending;
    private long scheduledMapFocus = -1;
    private kr.doggabi.masil.bookmark.BookmarkButtons bookmarks;
    private kr.doggabi.masil.location.MapLocationController mapLocation;
    private android.location.Location locationFix;

    @Override public void onCreate(@Nullable Bundle state) {
        super.onCreate(state);
        bookmarks = new kr.doggabi.masil.bookmark.BookmarkButtons(this);
        mapLocation = new kr.doggabi.masil.location.MapLocationController(this, fix -> {
            locationFix = fix;
            if (binding == null) return;
            if (map != null) {
                map.getLocationOverlay().setVisible(fix != null);
                if (fix != null) {
                    LatLng position = new LatLng(fix.getLatitude(), fix.getLongitude());
                    map.getLocationOverlay().setPosition(position);
                    model.mapFocus.cancel();
                    model.selection.cameraFitted = true;
                    map.moveCamera(CameraUpdate.scrollTo(position));
                }
            }
            renderData();
        }, loading -> {
            if (binding == null) return;
            binding.myLocation.setEnabled(!loading);
            binding.myLocation.setContentDescription(getString(loading ? R.string.map_location_loading : R.string.map_my_location));
            binding.myLocation.setAlpha(loading ? .5f : 1f);
        });
    }

    @Override public void onStart() {
        super.onStart();
        bookmarks.start();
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
            narration.topicPlayback().observe(getViewLifecycleOwner(), this::renderTopics);
        }
        markers = new SiteMarkerRenderer(requireContext());
        try (java.io.InputStream stream = requireContext().getAssets().open("map/jeongneung-map-points-v2.json")) {
            java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int count;
            while ((count = stream.read(buffer)) != -1) bytes.write(buffer, 0, count);
            heritagePoints = HeritagePoint.parse(new String(bytes.toByteArray(), java.nio.charset.StandardCharsets.UTF_8));
        } catch (java.io.IOException | org.json.JSONException | IllegalArgumentException error) {
            heritagePoints = Collections.emptyList();
            android.util.Log.w("HeritageMap", "Internal landmark data unavailable");
        }
        heritageMarkers = new HeritagePointRenderer(requireContext(), heritagePoints, this::showHeritagePoint);
        binding.heritageAttribution.setOnClickListener(v -> showHeritageSources());
        if (savedInstanceState != null) {
            selectedStorySiteId = savedInstanceState.getString("selectedStorySiteId");
            selectedStoryId = savedInstanceState.getString("selectedStoryId");
            previewSuppressed = savedInstanceState.getBoolean("previewSuppressed");
            detailSiteId = savedInstanceState.getString("detailSiteId");
            String pendingFocus = savedInstanceState.getString("pendingMapFocus");
            if (pendingFocus != null) model.mapFocus.request(pendingFocus);
            model.selection.category = savedInstanceState.getInt(STATE_CATEGORY, 0);
            model.selection.query = savedInstanceState.getString("query", "");
            model.selection.candidateSiteId = savedInstanceState.getString("candidate");
            model.selection.listMode = savedInstanceState.getBoolean("listMode");
            model.selection.cameraFitted = savedInstanceState.getBoolean("cameraFitted");
            double[] camera = savedInstanceState.getDoubleArray("camera");
            if (camera != null && camera.length == 5) restoredCamera = new CameraPosition(new LatLng(camera[0], camera[1]), camera[2], camera[3], camera[4]);
        }
        selectCategory(model.selection.category, false);
        binding.getRoot().setFocusableInTouchMode(true);
        binding.getRoot().requestFocus();
        binding.searchInput.setText(model.selection.query);
        binding.searchInput.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (binding.searchInput.hasFocus()) model.mapFocus.cancel();
                model.selection.query = s.toString(); renderData();
            }
            public void afterTextChanged(Editable text) { }
        });
        binding.searchInput.setOnEditorActionListener((v, action, event) -> { hideKeyboard(); return true; });
        binding.clearSearch.setOnClickListener(v -> binding.searchInput.setText(""));
        binding.toggleList.setOnClickListener(v -> { model.selection.listMode = !model.selection.listMode; hideKeyboard(); renderData(); });
        binding.refreshSites.setOnClickListener(v -> { if (!model.refresh()) notice(R.string.site_refresh_pending); });
        previewBack = new OnBackPressedCallback(false) {
            @Override public void handleOnBackPressed() {
                if (detailSiteId != null) closeDetail();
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
        getParentFragmentManager().setFragmentResultListener(HomeActivity.MAP_FOCUS_RESULT,
                getViewLifecycleOwner(), (key, request) -> browseFromCollection(request.getString(HomeActivity.EXTRA_MAP_SITE_ID)));
        binding.categoryAll.setOnClickListener(v -> selectCategory(0, true));
        binding.categoryTombs.setOnClickListener(v -> selectCategory(1, true));
        binding.categoryHistoric.setOnClickListener(v -> selectCategory(2, true));
        binding.accountButton.setOnClickListener(v -> showAccount());
        binding.mapTab.setSelected(true);
        binding.mapTab.setOnClickListener(v -> showMainMap());
        binding.fireTab.setOnClickListener(v -> openDetail(model.selection.candidateSiteId));
        binding.detail.detailBack.setOnClickListener(v -> closeDetail());
        binding.collectionTab.setOnClickListener(v -> startActivity(kr.doggabi.masil.collection.CollectionActivity.intent(requireContext())));
        binding.myLocation.setOnClickListener(v -> mapLocation.request());
        binding.zoomIn.setOnClickListener(v -> { model.mapFocus.cancel(); model.selection.cameraFitted = true; if (map != null) map.moveCamera(CameraUpdate.zoomIn()); });
        binding.zoomOut.setOnClickListener(v -> { model.mapFocus.cancel(); model.selection.cameraFitted = true; if (map != null) map.moveCamera(CameraUpdate.zoomOut()); });
        binding.north.setOnClickListener(v -> {
            if (map != null) {
                CameraPosition camera = map.getCameraPosition();
                map.moveCamera(CameraUpdate.toCameraPosition(
                        new CameraPosition(camera.target, camera.zoom, 0, 0)));
            }
        });
        binding.retryMap.setOnClickListener(v -> connectMap(true));
        // 미리보기 카드를 아래로 밀면 닫기(X) 버튼과 같이 카드만 닫는다.
        binding.previewScroll.setOnDismissListener(this::dismissPreview);
        binding.previewScroll.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,oright,ob) -> { updateMapControls(); updateMapPadding(); });
        binding.getRoot().addOnLayoutChangeListener((v,l,t,r,b,ol,ot,oright,ob) -> { updateMapControls(); updateMapPadding(); });
        connectMap(false);
    }

    private void selectCategory(int next, boolean announce) {
        if (announce) model.mapFocus.cancel();
        model.selection.category = next;
        TextView[] chips = {binding.categoryAll, binding.categoryTombs, binding.categoryHistoric};
        for (int i = 0; i < chips.length; i++) {
            chips[i].setSelected(i == next);
            chips[i].setTypeface(null, i == next ? Typeface.BOLD : Typeface.NORMAL);
        }
        if (announce) { hideKeyboard(); renderData(); }
    }

    private void showAccount() {
        startActivity(new Intent(requireContext(), kr.doggabi.masil.auth.AccountSettingsActivity.class));
    }

    private void connectMap(boolean retry) {
        if (binding == null || getChildFragmentManager().isStateSaved()) return;
        releaseListeners();
        markers.clear();
        mapProblem = false;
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
                    .locale(java.util.Locale.KOREAN)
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
            heritageCameraListener = (reason, animated) -> {
                if (reason == CameraUpdate.REASON_GESTURE) {
                    model.selection.cameraFitted = true;
                    model.mapFocus.cancel();
                }
                updateHeritageAttribution();
            };
            ready.addOnCameraChangeListener(heritageCameraListener);
            ready.setLocale(java.util.Locale.KOREAN);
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
            ready.setOnMapClickListener((point, position) -> { model.mapFocus.cancel(); model.selection.candidateSiteId = null; hideKeyboard(); renderData(); });
            renderData();
            controlsEnabled(true);
            loadListener = () -> {
                if (current(request) && !authFailed) {
                    handler.removeCallbacksAndMessages(null);
                    mapProblem = false;
                    binding.mapStatus.setVisibility(View.GONE);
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

    /** A useful map remains available even when a published style is absent or unavailable. */
    private void applyBuiltInWayfinding(NaverMap ready) {
        ready.setCustomStyleId("");
        // Navi does not support the transit layer. Basic supports walking context and transit.
        ready.setMapType(NaverMap.MapType.Basic);
        ready.setNightModeEnabled(true);
        ready.setLocale(java.util.Locale.KOREAN);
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
                ready.setLocale(java.util.Locale.KOREAN);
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

    private void renderData() {
        if (binding == null || model == null) return;
        List<Site> all = data == null || data.response == null ? Collections.emptyList() : data.response.items;
        if (data != null && data.response != null) model.selection.reconcile(all);
        visibleSites = model.selection.filter(all);
        binding.clearSearch.setVisibility(model.selection.query.isEmpty() ? View.GONE : View.VISIBLE);
        binding.resultCount.setText(data == null || (data.loading && data.response == null)
                ? getString(R.string.site_loading) : data.response == null ? getString(R.string.site_count_unavailable) : getString(R.string.site_count, visibleSites.size()));
        binding.refreshSites.setEnabled(data != null && !data.loading);
        binding.toggleList.setText(model.selection.listMode ? R.string.site_map_mode : R.string.site_list_mode);
        binding.resultBar.setVisibility(data != null && (!data.loading || data.response != null) ? View.VISIBLE : View.GONE);
        List<String> notices = new ArrayList<>();
        if (data != null && data.stale && data.fetchedAt != null) notices.add(getString(R.string.site_stale, dateFormat.format(data.fetchedAt)));
        if (data != null && data.error != null) notices.add(errorMessage(data));
        if (data != null && !data.loading && data.error != null && data.response == null)
            notices.add(getString(R.string.site_no_cache));
        if (data != null && data.cacheWriteFailed) notices.add(getString(R.string.site_cache_failed));
        binding.dataNotice.setText(android.text.TextUtils.join("\n", notices));
        binding.dataNotice.setVisibility(notices.isEmpty() ? View.GONE : View.VISIBLE);
        binding.siteListScroll.setVisibility(model.selection.listMode ? View.VISIBLE : View.GONE);
        binding.naverMapHost.setVisibility(model.selection.listMode ? View.INVISIBLE : View.VISIBLE);
        binding.mapControls.setVisibility(model.selection.listMode ? View.GONE : View.VISIBLE);
        if (model.selection.listMode) binding.mapStatus.setVisibility(View.GONE);
        else if (mapProblem) binding.mapStatus.setVisibility(View.VISIBLE);
        else if (map != null && map.isLoaded()) binding.mapStatus.setVisibility(View.GONE);
        binding.siteList.removeAllViews();
        if (model.selection.listMode) {
            boolean searchEmpty = !model.selection.query.isEmpty() && visibleSites.isEmpty()
                    && data != null && !data.loading && data.response != null && !all.isEmpty();
            if (searchEmpty) {
                TextView header = (TextView) getLayoutInflater()
                        .inflate(R.layout.item_search_empty_header, binding.siteList, false);
                header.setText(getString(R.string.site_search_no_results, model.selection.query));
                binding.siteList.addView(header);
            }
            for (Site site : (searchEmpty ? all : visibleSites)) {
                ItemSiteFallbackBinding row = ItemSiteFallbackBinding.inflate(getLayoutInflater(), binding.siteList, false);
                row.name.setText(site.name); row.persona.setText(SiteArtwork.subtitle(site));
                row.category.setText(SiteArtwork.address(site.siteId)); row.photo.setImageResource(SiteArtwork.photo(site.siteId));
                row.getRoot().setContentDescription(site.name + ", " + SiteArtwork.subtitle(site));
                row.getRoot().setOnClickListener(v -> onSitePreviewSelected(site.siteId));
                binding.siteList.addView(row.getRoot());
            }
        }
        boolean empty = data != null && !data.loading && visibleSites.isEmpty();
        boolean searchSuggestionsShown = model.selection.listMode && !model.selection.query.isEmpty()
                && data != null && !data.loading && data.response != null && !all.isEmpty();
        binding.dataEmpty.setVisibility(empty && !searchSuggestionsShown && (model.selection.listMode || !mapProblem) ? View.VISIBLE : View.GONE);
        if (empty && !searchSuggestionsShown) binding.dataEmpty.setText(data.response == null ? errorMessage(data)
                : getString(all.isEmpty() ? R.string.site_empty : R.string.site_no_results));
        Site selected = MapSelection.find(visibleSites, model.selection.candidateSiteId);
        Site detailSite = MapSelection.find(all, detailSiteId);
        boolean detailVisible = detailSite != null && overlayAllowsPreview;
        boolean previewVisible = selected != null && !previewSuppressed && overlayAllowsPreview && !detailVisible && !model.selection.listMode;
        binding.previewScroll.setVisibility(previewVisible ? View.VISIBLE : View.GONE);
        binding.detail.getRoot().setVisibility(detailVisible ? View.VISIBLE : View.GONE);
        if (heritageMarkers != null) heritageMarkers.render(map, showHeritagePoints(), visibleSites);
        updateHeritageAttribution();
        for (int i = 0; i < binding.getRoot().getChildCount(); i++) {
            View child = binding.getRoot().getChildAt(i);
            if (child != binding.detail.getRoot() && child != binding.bottomNav && child != binding.fireTab) child.setImportantForAccessibility(detailVisible
                    ? View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS : View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        }
        if (detailVisible) bindDetail(detailSite);
        if (previewBack != null) previewBack.setEnabled(previewVisible || detailVisible);
        if (selected != null) bindPreview(selected);
        updatePanelDock(previewVisible || detailVisible || model.selection.listMode || narrationOverlayInset > 0);
        binding.getRoot().post(this::updateMapControls);
        if (map != null && !authFailed) {
            markers.render(map, visibleSites, model.selection.candidateSiteId, heritagePoints, this::onMapMarkerSelected);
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
        }
    }

    private void browseFromCollection(String siteId) {
        if (!MapFocusRequest.isKnownSite(siteId)) return;
        model.mapFocus.cancel();
        cancelPlaceChange();
        cancelLocationStart();
        detailSiteId = null;
        previewSuppressed = true;
        model.selection.listMode = false;
        model.selection.query = "";
        selectCategory(0, false);
        binding.searchInput.setText("");
        model.selection.cameraFitted = true;
        model.mapFocus.request(siteId);
        if (getActivity() instanceof NarrationActivity) ((NarrationActivity) getActivity()).onMapCandidateSelected();
        hideKeyboard();
        renderData();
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
        if (horizontalControls && binding.mapControls.getVisibility() == View.VISIBLE) top += dp(52);
        int right = selected && landscape ? dp(320) : dp(horizontalControls ? 16 : landscape ? 120 : 84);
        int overlayBottom = Math.max(0, narrationOverlayInset - binding.bottomNav.getHeight());
        int bottom = selected && !landscape ? binding.previewScroll.getHeight() + overlayBottom : overlayBottom;
        bottom = Math.min(bottom, Math.max(0, binding.naverMapHost.getHeight() - top - dp(80)));
        top = Math.min(top, Math.max(0, binding.naverMapHost.getHeight() - bottom - dp(80)));
        if (top != paddingTop || right != paddingRight || bottom != paddingBottom) {
            paddingTop = top; paddingRight = right; paddingBottom = bottom;
            map.setContentPadding(0, top, right, bottom);
        }
    }

    private int mapHeaderBottom() {
        return binding.resultBar.getVisibility() == View.VISIBLE
                ? Math.max(binding.mapHeader.getBottom(), binding.resultBar.getBottom())
                : binding.mapHeader.getBottom();
    }

    private boolean showHeritagePoints() {
        return binding != null && model != null && map != null && !authFailed && !mapProblem
                && !model.selection.listMode && overlayAllowsPreview && detailSiteId == null
                && MapSelection.find(visibleSites, "JEONGNEUNG") != null && !heritagePoints.isEmpty();
    }

    private boolean canReadHeritagePoints() {
        return binding != null && model != null
                && MapSelection.find(visibleSites, "JEONGNEUNG") != null && !heritagePoints.isEmpty();
    }

    private void updateHeritageAttribution() {
        if (binding == null) return;
        binding.heritageAttribution.setVisibility(showHeritagePoints()
                && map.getCameraPosition().zoom >= HeritagePointRenderer.MIN_ZOOM ? View.VISIBLE : View.GONE);
    }

    private void showHeritagePoint(HeritagePoint point) {
        if (!canReadHeritagePoints() || MapSelection.find(visibleSites, point.siteId) == null) return;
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
        heritageDialog = new MaterialAlertDialogBuilder(requireContext()).setTitle(point.name)
                .setView(content.getRoot())
                .setPositiveButton(R.string.map_close, null).create();
        heritageDialog.show();
    }

    private void showHeritageSources() {
        String links = "<a href=\"https://www.openstreetmap.org/copyright\">© OpenStreetMap contributors · ODbL</a>";
        for (HeritagePoint point : heritagePoints)
            links += "<br><br><a href=\"" + point.coordinateSourceUrl + "\">"
                    + android.text.TextUtils.htmlEncode(point.name) + " · 지도 위치</a>";
        links += "<br><br><a href=\"https://mediahub.seoul.go.kr/archives/1278554\">서울시 내 손안에 서울 · 관람 지점 설명</a>"
                + "<br><br>홍살문 " + HeritagePointArtwork.credit("JEONGNEUNG-HONGSALMUN")
                + "<br><br>정자각 " + HeritagePointArtwork.credit("JEONGNEUNG-JEONGJAGAK")
                + "<br><br>사진은 축소본을 사용하며 화면에서 원본 비율을 유지해 표시합니다.";
        TextView credit = new TextView(requireContext());
        credit.setPadding(dp(24), dp(12), dp(24), dp(12));
        credit.setText(Html.fromHtml(links, Html.FROM_HTML_MODE_LEGACY));
        credit.setMovementMethod(LinkMovementMethod.getInstance());
        androidx.core.widget.NestedScrollView scroll = new androidx.core.widget.NestedScrollView(requireContext());
        scroll.addView(credit);
        if (heritageDialog != null) heritageDialog.dismiss();
        heritageDialog = new MaterialAlertDialogBuilder(requireContext()).setTitle(R.string.map_heritage_sources)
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

    private void updateMapControls() {
        if (binding == null || model == null || binding.getRoot().getHeight() == 0) return;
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
        ViewGroup.LayoutParams outer = binding.mapControls.getLayoutParams();
        int width = horizontal ? ViewGroup.LayoutParams.WRAP_CONTENT : dp(44);
        if (outer.width != width) { outer.width = width; binding.mapControls.setLayoutParams(outer); }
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

    /** A visible card, detail, or player docks to the bar; the fire button moves inside it. */
    private void updatePanelDock(boolean docked) {
        ViewGroup.LayoutParams fire = binding.fireTab.getLayoutParams();
        int fireHeight = dp(docked ? 66 : 111);
        if (fire.height != fireHeight) { fire.height = fireHeight; binding.fireTab.setLayoutParams(fire); }
        setFireGeometry(binding.fireGlow, 108, 108, docked ? -21 : 0);
        setFireGeometry(binding.fireRing, docked ? 44 : 60, docked ? 44 : 60, docked ? 0 : 24);
        setFireGeometry(binding.fireIcon, docked ? 24 : 30, docked ? 24 : 30, docked ? 10 : 39);
        ViewGroup.MarginLayoutParams label = (ViewGroup.MarginLayoutParams) binding.fireLabel.getLayoutParams();
        int labelTop = dp(docked ? 48 : 94);
        binding.fireLabel.setTextColor(androidx.core.content.ContextCompat.getColor(requireContext(), docked ? R.color.text_primary : R.color.text_muted));
        if (label.topMargin != labelTop) { label.topMargin = labelTop; binding.fireLabel.setLayoutParams(label); }
        int margin = Math.max(0, narrationOverlayInset - binding.bottomNav.getHeight());
        if (margin > 0) margin += dp(8); // Separate a candidate card from an existing mini player.
        for (View panel : new View[]{binding.previewScroll, binding.siteListScroll, binding.dataEmpty}) {
            ViewGroup.MarginLayoutParams params = (ViewGroup.MarginLayoutParams) panel.getLayoutParams();
            if (params.bottomMargin != margin) { params.bottomMargin = margin; panel.setLayoutParams(params); }
        }
    }

    private void setFireGeometry(View view, int width, int height, int top) {
        ViewGroup.MarginLayoutParams params = (ViewGroup.MarginLayoutParams) view.getLayoutParams();
        if (params.width == dp(width) && params.height == dp(height) && params.topMargin == dp(top)) return;
        params.width = dp(width); params.height = dp(height); params.topMargin = dp(top);
        view.setLayoutParams(params);
    }

    private String errorMessage(SiteRepository.State state) {
        if (state == null) return getString(R.string.site_error);
        if (state.retryAtMillis > System.currentTimeMillis()) return getString(R.string.site_rate_limited, dateFormat.format(java.time.Instant.ofEpochMilli(state.retryAtMillis)));
        if ("INVALID_RESPONSE".equals(state.error)) return getString(R.string.site_invalid);
        if ("NOT_CONFIGURED".equals(state.error) || "CONFIGURATION_ERROR".equals(state.error)) return getString(R.string.site_not_ready);
        return getString(R.string.site_error);
    }

    private void onMapMarkerSelected(String id) {
        model.mapFocus.cancel();
        requestPlaceSelection(id);
    }

    /** 목록에서 장소를 고르면 선택(전환 확인 포함)이 끝난 뒤 그 장소의 상세(해설 목록)를 바로 연다. */
    private void onSitePreviewSelected(String id) {
        model.mapFocus.cancel();
        requestPlaceSelection(id, true);
    }

    private void requestPlaceSelection(String id) { requestPlaceSelection(id, false); }

    private void requestPlaceSelection(String id, boolean thenOpenDetail) {
        cancelPlaceChange();
        boolean suggestion = model.selection.listMode && visibleSites.isEmpty() && !model.selection.query.isEmpty();
        List<Site> selectable = suggestion && data != null && data.response != null ? data.response.items : visibleSites;
        if (!model.selection.stage(selectable, id)) return;
        long ticket = model.selection.pendingTicket();
        NarrationActivity host = getActivity() instanceof NarrationActivity ? (NarrationActivity) getActivity() : null;
        boolean discard = host != null && host.hasSessionForOtherPlace(id);
        boolean changed = model.selection.candidateSiteId != null && !id.equals(model.selection.candidateSiteId);
        Runnable commit = () -> {
            List<Site> currentSites = suggestion && data != null && data.response != null ? data.response.items : visibleSites;
            if (binding == null || !model.selection.commitStaged(currentSites, ticket)) return;
            collectionPlaceChangePending = false;
            if (discard) host.discardForPlaceChange();
            if (changed || discard) { selectedStorySiteId = null; selectedStoryId = null; }
            if (suggestion) {
                model.selection.category = 0;
                selectCategory(0, false);
                binding.searchInput.setText("");
            }
            applyPlaceSelection();
            // List and empty-result suggestions open detail only after selection commits.
            if (thenOpenDetail) openDetail(id);
        };
        Runnable cancelled = () -> {
            if (model != null && model.selection.pendingTicket() == ticket) {
                collectionPlaceChangePending = false;
                model.selection.cancelStaged();
            }
        };
        if (!changed && !discard) { commit.run(); return; }
        if (host != null) host.pauseForPlaceChange();
        if (discard) {
            // Collection owns save eligibility and the save/discard/cancel result. Selection is
            // unchanged while loading, previewing or saving, and changes only after success/discard.
            collectionPlaceChangePending = true;
            host.confirmPlaceChange(commit, cancelled);
            return;
        }
        Site target = MapSelection.find(selectable, id);
        placeChangeDialog = new MaterialAlertDialogBuilder(requireContext())
                .setTitle(getString(R.string.site_change_title, target.name))
                .setMessage(R.string.site_change_body)
                .setNegativeButton(R.string.site_change_cancel, (d, which) -> cancelled.run())
                .setPositiveButton(R.string.site_change_confirm, (d, which) -> commit.run())
                .create();
        placeChangeDialog.setOnDismissListener(d -> { cancelled.run(); placeChangeDialog = null; });
        placeChangeDialog.show();
    }

    private void cancelPlaceChange() {
        if (model != null) model.selection.cancelStaged();
        boolean cancelCollection = collectionPlaceChangePending;
        collectionPlaceChangePending = false;
        if (cancelCollection && getActivity() instanceof NarrationActivity) {
            ((NarrationActivity) getActivity()).cancelPendingPlaceChange();
        }
        if (placeChangeDialog != null) placeChangeDialog.dismiss();
        placeChangeDialog = null;
    }

    private void applyPlaceSelection() {
        previewSuppressed = false;
        if (requireActivity() instanceof NarrationActivity) ((NarrationActivity) requireActivity()).onMapCandidateSelected();
        hideKeyboard(); renderData(); binding.previewScroll.scrollTo(0, 0);
    }

    private void bindPreview(Site site) {
        binding.preview.distance.setText(distanceLabel(site));
        binding.preview.distance.setOnClickListener(v -> mapLocation.request());
        binding.preview.name.setText(site.name); binding.preview.category.setText(SiteArtwork.subtitle(site));
        binding.preview.persona.setText(site.persona);
        binding.preview.persona.setContentDescription(getString(R.string.site_storyteller, site.persona));
        binding.preview.photo.setImageResource(SiteArtwork.photo(site.siteId));
        bookmarks.bind(binding.preview.save, site.siteId, site.name);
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
    private void showMainMap() {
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

    private void bindDetail(Site site) {
        binding.detail.detailDistance.setText(distanceLabel(site));
        binding.detail.detailDistance.setOnClickListener(v -> mapLocation.request());
        boolean ready = site.story != null && site.story.hasBundledAudio(site.siteId);
        boolean selected = ready && site.siteId.equals(selectedStorySiteId) && site.story.storyId.equals(selectedStoryId);
        binding.detail.detailPhoto.setImageResource(SiteArtwork.photo(site.siteId));
        binding.detail.detailName.setText(site.name);
        binding.detail.detailSubtitle.setText(SiteArtwork.subtitle(site));
        binding.detail.detailAddress.setText(SiteArtwork.address(site.siteId));
        binding.detail.detailBannerTitle.setText(getString(R.string.site_detail_banner, site.name));
        binding.detail.detailChapterTitle.setText(site.story != null ? site.story.title : getString(R.string.site_story_pending));
        binding.detail.detailChapterMeta.setText(ready ? (selected ? R.string.location_story_selected : R.string.location_story_tap_to_start) : R.string.map_narration_not_ready);
        binding.detail.detailChapter.setSelected(selected);
        // 기본 해설은 장소마다 하나라 따로 고르지 않아도 된다. 카드나 '해설 시작하기'를 누르면 바로 해설 화면으로 간다.
        binding.detail.detailStoryHint.setVisibility(View.GONE);
        binding.detail.detailChapterNumber.setVisibility(ready ? View.VISIBLE : View.GONE);
        binding.detail.detailChapter.setEnabled(ready);
        binding.detail.detailChapter.setAlpha(ready ? 1f : .6f);
        binding.detail.detailStart.setEnabled(ready);
        bookmarks.bind(binding.detail.detailSave, site.siteId, site.name);
        binding.detail.detailPhotoCredit.setOnClickListener(v -> showPhotoCredit(site));
        binding.detail.detailStart.setOnClickListener(v -> openNarration(site.siteId));
        binding.detail.detailChapter.setOnClickListener(v -> {
            selectBasicStory(site);
            bindDetail(site);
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
        binding.detail.detailTopicsTitle.setText(getString(R.string.topic_section_title_site, titleSite != null ? titleSite.name : ""));
        // 도감 모으기 진행률은 청취 묶음이 있는 장소(현재 정릉)에서만 보여 준다.
        binding.detail.detailBundleProgress.setVisibility(
                kr.doggabi.masil.collection.ListeningBundle.load(requireContext(), siteStoryId(siteId)) != null ? View.VISIBLE : View.GONE);
        if (!siteId.equals(topicSiteId) || topicCards.size() != topics.size()) {
            binding.detail.detailTopicList.removeAllViews();
            topicCards.clear();
            LayoutInflater inflater = LayoutInflater.from(requireContext());
            for (NarrationTopic topic : topics) {
                View card = inflater.inflate(R.layout.item_topic_card, binding.detail.detailTopicList, false);
                card.setTag(topic);
                ((TextView) card.findViewById(R.id.topicNumber)).setText(String.valueOf(topic.displayOrder));
                ((TextView) card.findViewById(R.id.topicTitle)).setText(topic.title);
                ((TextView) card.findViewById(R.id.topicDescription)).setText(topic.description);
                card.setOnClickListener(v -> onTopicClicked(topic));
                binding.detail.detailTopicList.addView(card);
                topicCards.add(card);
            }
            topicSiteId = siteId;
        }
        if (narration != null) renderTopics(narration.topicPlayback().getValue());
    }

    private String siteStoryId(String siteId) {
        kr.doggabi.masil.site.StoryContent content = kr.doggabi.masil.site.StoryContent.forSite(siteId);
        return content == null ? "" : content.storyId;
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
        if (binding != null && narration != null) {
            binding.detail.detailBundleProgress.setText(getString(R.string.collection_bundle_progress,
                    kr.doggabi.masil.collection.CollectionHooks.percent(requireContext(), narration.story.storyId)));
        }

        if (binding == null) return;
        for (View card : topicCards) {
            NarrationTopic topic = (NarrationTopic) card.getTag();
            boolean selected = playback != null && topic.narrationId.equals(playback.currentId);
            boolean completed = playback != null && playback.completed.contains(topic.narrationId);
            NarrationPlayer.State state = selected ? playback.state : NarrationPlayer.State.IDLE;
            boolean playing = state == NarrationPlayer.State.PLAYING;
            card.setBackgroundResource(selected ? R.drawable.topic_card_selected : R.drawable.site_story_background);

            long duration = selected && playback.durationMs > 0 ? playback.durationMs : topic.durationMs;
            long seconds = Math.round(duration / 1000.0);
            String length = getString(R.string.topic_duration, seconds / 60, seconds % 60);
            String status;
            if (!topic.hasAudio()) status = getString(R.string.topic_pending_badge);
            else if (selected && playing) status = getString(R.string.topic_state_playing);
            else if (selected && state == NarrationPlayer.State.PAUSED) status = getString(R.string.topic_state_paused);
            else if (selected && (state == NarrationPlayer.State.LOADING || state == NarrationPlayer.State.READY)) status = getString(R.string.topic_state_loading);
            else if (completed || (selected && state == NarrationPlayer.State.COMPLETED)) status = getString(R.string.topic_state_completed);
            else status = topic.category;
            TextView meta = card.findViewById(R.id.topicMeta);
            meta.setText(length + " · " + status);
            meta.setTextColor(requireContext().getColor(selected || !topic.hasAudio() ? R.color.accent_dokkaebi : R.color.text_muted));

            android.widget.ImageView icon = card.findViewById(R.id.topicPlay);
            icon.setImageResource(playing ? R.drawable.ic_pause_small : R.drawable.ic_play_small);
            icon.setAlpha(topic.hasAudio() ? 1f : .35f);
            card.setContentDescription(topic.displayOrder + ". " + topic.title + ", " + length + ", " + status + ". "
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

    private void openDirections(Site site) {
        if (site.provisional()) {
            new MaterialAlertDialogBuilder(requireContext()).setTitle(R.string.site_destination_unverified)
                    .setMessage(getString(R.string.site_destination_check, site.name, SiteArtwork.address(site.siteId)))
                    .setNegativeButton(R.string.map_close, null)
                    .setPositiveButton(R.string.site_search_address, (d, w) -> launchDirections(site)).show();
        } else launchDirections(site);
    }

    private void launchDirections(Site site) {
        String uri = SiteDirections.appUri(site, SiteArtwork.address(site.siteId), requireContext().getPackageName());
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(uri)).setPackage("com.nhn.android.nmap"));
        } catch (android.content.ActivityNotFoundException | SecurityException e) {
            showDirectionsFallback(site);
        }
    }

    private void showDirectionsFallback(Site site) {
        new MaterialAlertDialogBuilder(requireContext()).setTitle(R.string.site_directions_app_unavailable)
                .setMessage(getString(R.string.site_destination_fallback, site.name, SiteArtwork.address(site.siteId)))
                .setNegativeButton(R.string.map_close, null)
                .setPositiveButton(R.string.site_search_web, (d, w) -> {
                    try { startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(
                            SiteDirections.webUri(SiteArtwork.address(site.siteId))))); }
                    catch (android.content.ActivityNotFoundException | SecurityException ignored) {
                        new MaterialAlertDialogBuilder(requireContext()).setTitle(R.string.site_web_unavailable)
                                .setMessage(site.name + "\n" + SiteArtwork.address(site.siteId))
                                .setPositiveButton(R.string.map_close, null).show();
                    }
                }).show();
    }

    private String distanceLabel(Site site) {
        if (locationFix == null) return getString(R.string.site_distance_unconfirmed);
        float[] result = new float[1];
        SiteVisitLocation target = SiteVisitLocation.resolve(site);
        android.location.Location.distanceBetween(locationFix.getLatitude(), locationFix.getLongitude(), target.lat, target.lng, result);
        String distance = result[0] < 1000 ? getString(R.string.site_distance_m, Math.round(result[0]))
                : getString(R.string.site_distance_km, result[0] / 1000);
        return distance;
    }

    private void showPhotoCredit(Site site) {
        TextView credit = new TextView(requireContext()); credit.setPadding(dp(24), dp(12), dp(24), dp(12));
        credit.setText(Html.fromHtml(SiteArtwork.credit(site.siteId), Html.FROM_HTML_MODE_LEGACY));
        credit.setMovementMethod(LinkMovementMethod.getInstance());
        new MaterialAlertDialogBuilder(requireContext()).setTitle(R.string.site_photo_credit).setView(credit)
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

    private void notice(int message) {
        Snackbar.make(binding.getRoot(), message, Snackbar.LENGTH_SHORT)
                .setAnchorView(binding.bottomNav).show();
    }

    private void releaseListeners() {
        handler.removeCallbacksAndMessages(null);
        if (map != null) {
            if (loadListener != null) map.removeOnLoadListener(loadListener);
            if (heritageCameraListener != null) map.removeOnCameraChangeListener(heritageCameraListener);
            map.setOnMapClickListener(null);
        }
        if (sdk != null && sdk.getOnAuthFailedListener() == authListener) sdk.setOnAuthFailedListener(null);
        loadListener = null;
        heritageCameraListener = null;
        authListener = null;
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        outState.putString("pendingMapFocus", model.mapFocus.pendingSiteId());
        outState.putString("selectedStorySiteId", selectedStorySiteId);
        outState.putString("selectedStoryId", selectedStoryId);
        outState.putBoolean("previewSuppressed", previewSuppressed);
        outState.putString("detailSiteId", detailSiteId);
        outState.putInt(STATE_CATEGORY, model.selection.category);
        outState.putString("query", model.selection.query);
        outState.putString("candidate", model.selection.candidateSiteId);
        outState.putBoolean("listMode", model.selection.listMode);
        outState.putBoolean("cameraFitted", model.selection.cameraFitted);
        CameraPosition camera = map == null ? restoredCamera : map.getCameraPosition();
        if (camera != null) outState.putDoubleArray("camera", new double[]{camera.target.latitude, camera.target.longitude, camera.zoom, camera.tilt, camera.bearing});
        super.onSaveInstanceState(outState);
    }

    @Override
    public void onStop() {
        mapLocation.cancel();
        locationFix = null;
        if (map != null) map.getLocationOverlay().setVisible(false);
        if (binding != null) renderData();
        bookmarks.stop();
        cancelPlaceChange();
        super.onStop();
    }

    @Override
    public void onDestroyView() {
        bookmarks.clearViews();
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
        binding = null;
        super.onDestroyView();
    }
}
