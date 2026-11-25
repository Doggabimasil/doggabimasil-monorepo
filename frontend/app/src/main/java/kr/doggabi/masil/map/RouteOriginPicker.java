package kr.doggabi.masil.map;

import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;

import java.util.List;
import com.naver.maps.geometry.LatLng;

import java.util.function.Consumer;
import java.util.function.Supplier;

import kr.doggabi.masil.R;
import kr.doggabi.masil.databinding.DialogRouteOriginBinding;
import kr.doggabi.masil.databinding.ItemOriginPlaceBinding;
import okhttp3.Call;

final class RouteOriginPicker {
    private final AppCompatActivity activity;
    private final DirectionsApi directions;
    private final Consumer<DirectionsApi.AddressMatch> selectOrigin;
    private final Supplier<LatLng> currentPosition;
    private BottomSheetDialog dialog;
    private Call searchCall;
    private int requestVersion;

    RouteOriginPicker(AppCompatActivity activity, DirectionsApi directions,
                      Consumer<DirectionsApi.AddressMatch> selectOrigin, Supplier<LatLng> currentPosition) {
        this.activity = activity;
        this.directions = directions;
        this.selectOrigin = selectOrigin;
        this.currentPosition = currentPosition;
    }

    void show(String query, int maxHeight) {
        if (dialog != null) return;
        var view = DialogRouteOriginBinding.inflate(activity.getLayoutInflater());
        view.addressInput.setText(query);
        view.addressInput.setSelection(query.length());

        BottomSheetDialog sheet = new BottomSheetDialog(activity);
        dialog = sheet;
        sheet.setContentView(view.getRoot());
        if (maxHeight > 0) sheet.getBehavior().setMaxHeight(maxHeight);
        sheet.getBehavior().setSkipCollapsed(true);
        sheet.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
        sheet.setOnDismissListener(ignored -> {
            if (dialog == sheet) {
                dialog = null;
                cancelSearch();
            }
        });
        Window window = sheet.getWindow();
        if (window != null) {
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                    | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        }
        view.originSearchClose.setOnClickListener(v -> sheet.dismiss());
        view.originUseMyLocation.setOnClickListener(v -> choose(sheet, null));
        view.originSearchSubmit.setOnClickListener(v -> search(sheet, view));
        view.addressInput.setOnEditorActionListener((v, action, event) -> {
            if (action != EditorInfo.IME_ACTION_SEARCH) return false;
            search(sheet, view);
            return true;
        });
        view.addressInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) { }
            @Override public void afterTextChanged(Editable text) {
                cancelSearch();
                view.originSearchSubmit.setEnabled(true);
                view.addressField.setError(null);
                view.originResults.removeAllViews();
                view.originResultsScroll.setVisibility(View.GONE);
                view.originSearchStatus.setText(R.string.directions_address_hint);
            }
        });

        view.addressInput.requestFocus();
        sheet.show();
    }

    void dismiss() {
        if (dialog != null) dialog.dismiss();
    }

    private void search(BottomSheetDialog sheet, DialogRouteOriginBinding view) {
        if (dialog != sheet || searchCall != null) return;
        String query = view.addressInput.getText() == null ? "" : view.addressInput.getText().toString().trim();
        if (query.length() < 2) {
            view.addressField.setError(activity.getString(R.string.directions_address_required));
            return;
        }
        view.addressField.setError(null);
        view.originResults.removeAllViews();
        view.originResultsScroll.setVisibility(View.GONE);
        view.originSearchStatus.setText(R.string.directions_address_loading);
        view.originSearchSubmit.setEnabled(false);
        Window window = sheet.getWindow();
        if (window != null) {
            WindowCompat.getInsetsController(window, view.getRoot()).hide(WindowInsetsCompat.Type.ime());
        }
        int version = ++requestVersion;
        searchCall = directions.searchAddress(query, currentPosition.get(), (matches, status) -> activity.runOnUiThread(() -> {
            if (dialog != sheet || version != requestVersion || activity.isFinishing() || activity.isDestroyed()) return;
            searchCall = null;
            view.originSearchSubmit.setEnabled(true);
            if (status != 200 || matches.isEmpty()) {
                view.originSearchStatus.setText(status == 200 ? R.string.directions_address_empty
                        : status == 429 ? R.string.directions_limit : status == 503
                        ? R.string.directions_service_unavailable : R.string.directions_address_error);
                return;
            }
            renderMatches(sheet, view, matches);
        }));
    }

    private void renderMatches(BottomSheetDialog sheet, DialogRouteOriginBinding view,
                               List<DirectionsApi.AddressMatch> matches) {
        view.originSearchStatus.setText(activity.getResources().getQuantityString(
                R.plurals.directions_address_result_count, matches.size(), matches.size()));
        for (DirectionsApi.AddressMatch match : matches) {
            ItemOriginPlaceBinding row = ItemOriginPlaceBinding.inflate(activity.getLayoutInflater(), view.originResults, false);
            row.originPlaceName.setText(match.address());
            if (!match.detail().isBlank()) {
                row.originPlaceAddress.setText(match.detail());
                row.originPlaceAddress.setVisibility(View.VISIBLE);
            }
            row.getRoot().setOnClickListener(v -> choose(sheet, match));
            view.originResults.addView(row.getRoot());
        }
        view.originResultsScroll.scrollTo(0, 0);
        view.originResultsScroll.setVisibility(View.VISIBLE);
    }

    private void choose(BottomSheetDialog sheet, DirectionsApi.AddressMatch match) {
        if (dialog != sheet) return;
        sheet.dismiss();
        selectOrigin.accept(match);
    }

    private void cancelSearch() {
        requestVersion++;
        if (searchCall != null) searchCall.cancel();
        searchCall = null;
    }
}
