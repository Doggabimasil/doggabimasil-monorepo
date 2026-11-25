package kr.doggabi.masil.location;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.activity.result.ActivityResultCaller;
import androidx.lifecycle.Lifecycle;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import java.util.function.Consumer;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import kr.doggabi.masil.R;

/** Foreground-only map lookup. Never supplies narration/AI presence proof. */
public final class MapLocationController {
    private final Context context;
    private final BooleanSupplier active;
    private final Predicate<String> explainPermission;
    private final Consumer<Intent> launchSettings;
    private final BiConsumer<Location, Boolean> changed;
    private final Consumer<Boolean> loading;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final LocationManager manager;
    private final ActivityResultLauncher<String[]> permissions;
    private LocationListener listener;
    private AlertDialog dialog;
    private boolean permissionPending;
    private boolean interactiveRequest = true;
    private Runnable unavailable = () -> { };

    public void setOnUnavailableListener(Runnable listener) { unavailable = listener; }

    public MapLocationController(Fragment fragment, BiConsumer<Location, Boolean> changed, Consumer<Boolean> loading) {
        this(fragment.requireContext(), fragment,
                () -> fragment.isAdded() && fragment.getView() != null
                        && fragment.getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.STARTED),
                fragment::shouldShowRequestPermissionRationale, fragment::startActivity, changed, loading);
    }

    public MapLocationController(FragmentActivity activity, BiConsumer<Location, Boolean> changed,
                                 Consumer<Boolean> loading) {
        this(activity, activity,
                () -> !activity.isFinishing() && activity.getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.STARTED),
                activity::shouldShowRequestPermissionRationale, activity::startActivity, changed, loading);
    }

    private MapLocationController(Context context, ActivityResultCaller caller, BooleanSupplier active,
                                  Predicate<String> explainPermission, Consumer<Intent> launchSettings,
                                  BiConsumer<Location, Boolean> changed, Consumer<Boolean> loading) {
        this.context = context;
        this.active = active;
        this.explainPermission = explainPermission;
        this.launchSettings = launchSettings;
        this.changed = changed;
        this.loading = loading;
        manager = (LocationManager) context.getSystemService(Context.LOCATION_SERVICE);
        permissions = caller.registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), result -> {
            boolean requested = permissionPending;
            permissionPending = false;
            if (!requested || !active()) return;
            if (allowed()) locate(true);
            else show(R.string.map_location_denied, null);
        });
    }

    private boolean active() {
        return active.getAsBoolean();
    }

    private boolean allowed() {
        return context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                || context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    /** Entry lookup never requests permission or opens a failure/settings dialog. */
    public void requestAutomatically() {
        if (!active() || !allowed() || permissionPending || listener != null || dialog != null) return;
        locate(false);
    }

    public void request() {
        // An explicit request takes over a pending entry lookup and keeps its normal feedback.
        if (!interactiveRequest && listener != null) cancel();
        if (!active() || permissionPending || listener != null || dialog != null) return;
        if (allowed()) { locate(true); return; }
        interactiveRequest = true;
        boolean asked = context.getSharedPreferences("map-location", Context.MODE_PRIVATE)
                .getBoolean("asked", false);
        boolean settings = asked && !explainPermission.test(Manifest.permission.ACCESS_COARSE_LOCATION);
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(context, R.style.ThemeOverlay_Masil_MapDialog)
                .setTitle(R.string.map_my_location)
                .setMessage(settings ? R.string.map_location_settings : R.string.map_location_rationale)
                .setNegativeButton(R.string.location_later, (d, w) -> unavailable.run())
                .setPositiveButton(settings ? R.string.location_settings : R.string.location_allow, (d, w) -> {
                    if (settings) { unavailable.run(); openSettings(Settings.ACTION_APPLICATION_DETAILS_SETTINGS); }
                    else {
                        permissionPending = true;
                        context.getSharedPreferences("map-location", Context.MODE_PRIVATE)
                                .edit().putBoolean("asked", true).apply();
                        permissions.launch(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION});
                    }
                });
        display(builder);
    }

    @SuppressWarnings("MissingPermission")
    private void locate(boolean interactive) {
        cancel();
        interactiveRequest = interactive;
        changed.accept(null, !interactive);
        if (manager == null || !manager.isLocationEnabled()) {
            show(R.string.map_location_disabled, Settings.ACTION_LOCATION_SOURCE_SETTINGS);
            return;
        }
        Location recent = null;
        for (String provider : manager.getProviders(true)) {
            try {
                Location cached = manager.getLastKnownLocation(provider);
                if (isUsable(cached) && (recent == null
                        || cached.getElapsedRealtimeNanos() > recent.getElapsedRealtimeNanos())) recent = cached;
            } catch (SecurityException | IllegalArgumentException ignored) { /* Try the other providers. */ }
        }
        if (recent != null) {
            publishFix(recent);
            return;
        }
        loading.accept(true);
        listener = new LocationListener() {
            @Override public void onLocationChanged(Location location) {
                if (listener != this || !active() || !allowed()) return;
                if (isUsable(location)) publishFix(location);
            }
            @Override public void onProviderDisabled(String provider) { }
            @Override public void onProviderEnabled(String provider) { }
            @Override public void onStatusChanged(String provider, int status, Bundle extras) { }
        };
        handler.postDelayed(() -> {
            cancel();
            changed.accept(null, false);
            if (active()) show(R.string.map_location_failed, null);
        }, 15_000);
        int requested = 0;
        for (String provider : new String[]{LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER}) {
            try {
                if (manager.isProviderEnabled(provider)) {
                    manager.requestLocationUpdates(provider, 0, 0, listener, Looper.getMainLooper());
                    requested++;
                }
            } catch (SecurityException | IllegalArgumentException ignored) { /* Try the other provider. */ }
        }
        if (requested == 0) {
            cancel();
            show(R.string.map_location_failed, null);
        }
    }

    private boolean isUsable(Location location) {
        return location != null && MapLocationFix.usable(location.getLatitude(), location.getLongitude(),
                location.hasAccuracy() ? location.getAccuracy() : Float.NaN, ageMillis(location));
    }

    private long ageMillis(Location location) {
        return (SystemClock.elapsedRealtimeNanos() - location.getElapsedRealtimeNanos()) / 1_000_000;
    }

    private void publishFix(Location location) {
        boolean automatic = !interactiveRequest;
        cancel();
        changed.accept(location, automatic);
        handler.postDelayed(() -> changed.accept(null, automatic),
                Math.max(0, MapLocationFix.MAX_AGE_MS - ageMillis(location)));
    }

    private void show(int body, String settingsAction) {
        unavailable.run();
        if (!interactiveRequest) return;
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(context, R.style.ThemeOverlay_Masil_MapDialog)
                .setTitle(R.string.map_my_location).setMessage(body)
                .setNegativeButton(R.string.map_close, null);
        if (settingsAction != null) builder.setPositiveButton(R.string.location_settings, (d, w) -> openSettings(settingsAction));
        display(builder);
    }

    private void openSettings(String action) {
        Intent intent = new Intent(action);
        if (Settings.ACTION_APPLICATION_DETAILS_SETTINGS.equals(action))
            intent.setData(Uri.parse("package:" + context.getPackageName()));
        try { launchSettings.accept(intent); }
        catch (android.content.ActivityNotFoundException ignored) { show(R.string.map_location_settings_unavailable, null); }
        // Returning from Settings requires another explicit tap; no automatic lookup/playback.
    }

    private void display(MaterialAlertDialogBuilder builder) {
        AlertDialog next = builder.create();
        dialog = next;
        next.setOnDismissListener(d -> { if (dialog == next) dialog = null; });
        next.setOnCancelListener(d -> unavailable.run());
        next.show();
    }

    public void cancel() {
        permissionPending = false;
        handler.removeCallbacksAndMessages(null);
        if (listener != null && manager != null) {
            try { manager.removeUpdates(listener); } catch (SecurityException ignored) { }
        }
        listener = null;
        loading.accept(false);
        if (dialog != null) dialog.dismiss();
    }
}
