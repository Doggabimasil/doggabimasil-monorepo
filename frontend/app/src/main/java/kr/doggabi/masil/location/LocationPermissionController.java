package kr.doggabi.masil.location;

import android.Manifest;
import android.content.Intent;
import android.content.Context;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.provider.Settings;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;
import androidx.annotation.NonNull;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import kr.doggabi.masil.R;

/** Foreground permission only. Stop/rotation cancels playback intent, not the user's selection. */
public final class LocationPermissionController implements DefaultLifecycleObserver {
    private final AppCompatActivity activity;
    private final PendingLocationAction pending = new PendingLocationAction();
    private final ActivityResultLauncher<String[]> launcher;
    private AlertDialog dialog;
    private boolean resumed, requesting;

    public static boolean hasPrecise(Context context) {
        return context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    public LocationPermissionController(AppCompatActivity activity) {
        this.activity = activity;
        launcher = activity.registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), result -> {
            requesting = false;
            boolean active = pending.pending();
            boolean allowed = hasPrecise(activity);
            pending.result(allowed);
            if (active && !allowed) Toast.makeText(activity,
                    activity.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                            ? R.string.location_precise_needed : R.string.location_denied, Toast.LENGTH_LONG).show();
            if (resumed) pending.resume();
        });
        activity.getLifecycle().addObserver(this);
    }

    public void run(Runnable action) {
        if (!resumed || requesting || dialog != null || pending.pending()) return;
        if (hasPrecise(activity)) { action.run(); return; }
        boolean asked = activity.getPreferences(Context.MODE_PRIVATE).getBoolean("locationAsked", false);
        boolean settings = asked && !activity.shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION);
        View dialogView = LayoutInflater.from(activity).inflate(R.layout.dialog_location_permission, null, false);
        ((TextView) dialogView.findViewById(R.id.dialogTitle)).setText(R.string.location_permission_title);
        ((TextView) dialogView.findViewById(R.id.dialogBody)).setText(settings ? R.string.location_settings_body : R.string.location_permission_body);
        MaterialButton positive = dialogView.findViewById(R.id.dialogPositive);
        positive.setText(settings ? R.string.location_settings : R.string.location_allow);
        dialog = new MaterialAlertDialogBuilder(activity)
                .setView(dialogView)
                .create();
        positive.setOnClickListener(v -> {
            dialog.dismiss();
            if (settings) {
                pending.cancel();
                activity.startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + activity.getPackageName())));
            } else {
                if (!pending.begin(action)) return;
                activity.getPreferences(Context.MODE_PRIVATE).edit().putBoolean("locationAsked", true).apply();
                requesting = true;
                launcher.launch(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION});
            }
        });
        dialogView.findViewById(R.id.dialogNegative).setOnClickListener(v -> {
            dialog.dismiss();
            pending.cancel();
        });
        dialog.setOnDismissListener(d -> dialog = null);
        dialog.show();
    }
    public void cancel() {
        pending.cancel();
        if (dialog != null) { dialog.dismiss(); dialog = null; }
    }
    @Override public void onResume(@NonNull LifecycleOwner owner) { resumed = true; pending.resume(); }
    @Override public void onPause(@NonNull LifecycleOwner owner) { resumed = false; }
    @Override public void onStop(@NonNull LifecycleOwner owner) { cancel(); }
    @Override public void onDestroy(@NonNull LifecycleOwner owner) { cancel(); }
}
