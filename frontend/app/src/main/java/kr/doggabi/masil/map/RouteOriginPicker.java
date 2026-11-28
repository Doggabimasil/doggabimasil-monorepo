package kr.doggabi.masil.map;

import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import com.naver.maps.geometry.LatLng;
import java.util.function.Consumer;
import java.util.function.Supplier;
import kr.doggabi.masil.R;
import kr.doggabi.masil.databinding.ActivitySiteDirectionsBinding;
import kr.doggabi.masil.databinding.ItemOriginPlaceBinding;
import okhttp3.Call;

final class RouteOriginPicker {
    private final AppCompatActivity activity;
    private final ActivitySiteDirectionsBinding view;
    private final DirectionsApi directions;
    private final Consumer<DirectionsApi.AddressMatch> choose;
    private final Supplier<LatLng> near;
    private final Runnable useMyLocation;
    private final Runnable searchLater = this::search;
    private Call request;
    private int version;
    private String label = "";

    RouteOriginPicker(AppCompatActivity activity, ActivitySiteDirectionsBinding view, DirectionsApi directions,
                      Consumer<DirectionsApi.AddressMatch> choose, Supplier<LatLng> near,
                      Runnable useMyLocation, Runnable onEdit) {
        this.activity = activity;
        this.view = view;
        this.directions = directions;
        this.choose = choose;
        this.near = near;
        this.useMyLocation = useMyLocation;
        view.routeOrigin.setOnFocusChangeListener((v, focused) -> {
            if (focused) {
                onEdit.run();
                view.originSuggestionsPanel.setVisibility(View.VISIBLE);
                view.routeOrigin.setText("");
                resetRows();
            } else {
                cancel();
                view.originSuggestionsPanel.setVisibility(View.GONE);
                view.routeOrigin.setError(null);
                view.routeOrigin.setText(label);
            }
        });
        view.routeOrigin.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            public void onTextChanged(CharSequence s, int start, int before, int count) { }
            public void afterTextChanged(Editable s) {
                if (!editing()) return;
                cancel();
                view.routeOrigin.setError(null);
                resetRows();
                if (s.toString().trim().length() >= 2) view.routeOrigin.postDelayed(searchLater, 320);
            }
        });
        view.originUseMyLocation.setOnClickListener(v -> {
            dismiss();
            useMyLocation.run();
        });
        view.routeOrigin.setOnEditorActionListener((v, action, event) -> {
            if (action != EditorInfo.IME_ACTION_SEARCH) return false;
            cancel();
            search();
            return true;
        });
    }

    boolean editing() { return view.routeOrigin.hasFocus(); }

    void setLabel(String next) {
        label = next;
        if (!editing() && !label.contentEquals(view.routeOrigin.getText())) view.routeOrigin.setText(label);
    }

    void show() {
        view.routeOrigin.requestFocus();
        WindowCompat.getInsetsController(activity.getWindow(), view.routeOrigin).show(WindowInsetsCompat.Type.ime());
    }

    void dismiss() {
        cancel();
        if (editing()) {
            view.getRoot().requestFocus();
            WindowCompat.getInsetsController(activity.getWindow(), view.routeOrigin).hide(WindowInsetsCompat.Type.ime());
        }
    }

    private void cancel() {
        version++;
        view.routeOrigin.removeCallbacks(searchLater);
        if (request != null) request.cancel();
        request = null;
    }

    private void resetRows() {
        view.originMatches.removeAllViews();
    }

    private void search() {
        String query = view.routeOrigin.getText().toString().trim();
        if (!editing() || query.length() < 2) return;
        int generation = ++version;
        request = directions.searchAddress(query, near.get(), (matches, status) -> activity.runOnUiThread(() -> {
            if (version != generation || !editing() || activity.isDestroyed()) return;
            request = null;
            resetRows();
            if (matches.isEmpty()) view.routeOrigin.setError(activity.getString(status == 200
                    ? R.string.directions_address_empty : R.string.directions_address_error));
            for (var match : matches) addRow(match.address(), match.detail(), match);
            view.originSuggestions.scrollTo(0, 0);
        }));
    }

    private void addRow(String name, String address, DirectionsApi.AddressMatch match) {
        var row = ItemOriginPlaceBinding.inflate(activity.getLayoutInflater(), view.originMatches, false);
        row.originPlaceName.setText(name);
        row.originPlaceAddress.setText(address);
        row.originPlaceAddress.setVisibility(address.isBlank() ? View.GONE : View.VISIBLE);
        row.getRoot().setOnClickListener(v -> {
            dismiss();
            choose.accept(match);
        });
        view.originMatches.addView(row.getRoot());
    }
}
