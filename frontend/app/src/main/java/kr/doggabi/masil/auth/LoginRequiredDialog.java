package kr.doggabi.masil.auth;

import android.app.Activity;
import android.content.Intent;

import androidx.annotation.StringRes;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import kr.doggabi.masil.R;

public final class LoginRequiredDialog {
    private LoginRequiredDialog() {}

    public static void show(Activity activity, @StringRes int message, boolean reauthenticate) {
        show(activity, activity.getString(message), () -> {
            if (reauthenticate) AuthSession.signOut(activity);
            activity.startActivity(new Intent(activity, StartActivity.class));
        });
    }

    public static void show(Activity activity, CharSequence message, Runnable openLogin) {
        if (activity.isFinishing() || activity.isDestroyed()) return;
        new MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.login_required_dialog_title)
                .setMessage(message)
                .setNegativeButton(R.string.login_required_dialog_close, null)
                .setPositiveButton(R.string.go_login, (dialog, which) -> openLogin.run())
                .show();
    }
}
