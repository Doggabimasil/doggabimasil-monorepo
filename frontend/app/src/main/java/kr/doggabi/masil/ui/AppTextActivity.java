package kr.doggabi.masil.ui;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import androidx.appcompat.app.AppCompatActivity;
import kr.doggabi.masil.narration.AudioSettings;

/** Applies the app text preference on top of the device's font scale. */
public abstract class AppTextActivity extends AppCompatActivity {
    private static final String LARGE_TEXT = "large_text";
    private boolean largeTextAtCreation;

    @Override
    protected void attachBaseContext(Context base) {
        largeTextAtCreation = usesLargeText(base);
        if (largeTextAtCreation) {
            Configuration override = new Configuration();
            override.fontScale = base.getResources().getConfiguration().fontScale * 1.2f;
            base = base.createConfigurationContext(override);
        }
        super.attachBaseContext(base);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (largeTextAtCreation != usesLargeText(this)) recreate();
    }

    protected static boolean usesLargeText(Context context) {
        SharedPreferences preferences = textPreferences(context);
        if (!preferences.contains(LARGE_TEXT)) {
            // Upgrades inherit the old setting once. Later text choices are independent.
            preferences.edit().putBoolean(LARGE_TEXT, AudioSettings.largeTranscript(context)).apply();
        }
        return preferences.getBoolean(LARGE_TEXT, false);
    }

    protected static void setLargeText(Context context, boolean large) {
        textPreferences(context).edit().putBoolean(LARGE_TEXT, large).apply();
    }

    private static SharedPreferences textPreferences(Context context) {
        return context.getSharedPreferences("display", Context.MODE_PRIVATE);
    }
}
