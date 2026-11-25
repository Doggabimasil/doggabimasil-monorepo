package kr.doggabi.masil.auth;

import android.Manifest;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.format.Formatter;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

import kr.doggabi.masil.BuildConfig;
import kr.doggabi.masil.R;
import kr.doggabi.masil.databinding.ActivityAccountSettingsBinding;
import kr.doggabi.masil.narration.AudioSettings;
import kr.doggabi.masil.ui.SystemInsets;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

public final class MyPageSettingsActivity extends AppCompatActivity {
    private static final String PAGE = "settings.page";
    private static final String DOCUMENT = "settings.document";
    /** 오픈소스·저작물 고지 원문. 라이브러리·글꼴·사진을 더하면 이 파일도 함께 고친다. */
    private static final String NOTICES = "third-party-notices.txt";
    private ActivityAccountSettingsBinding binding;

    static void open(Context context, int page) {
        context.startActivity(new Intent(context, MyPageSettingsActivity.class).putExtra(PAGE, page));
    }

    static void openLinkedAccount(Context context, String account) {
        context.startActivity(new Intent(context, MyPageSettingsActivity.class)
                .putExtra(PAGE, R.string.mypage_linked).putExtra(DOCUMENT, account));
    }

    private kr.doggabi.masil.ui.SettingsRows rows;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        SystemInsets.enableDarkEdgeToEdge(this);
        binding = ActivityAccountSettingsBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        SystemInsets.applyToContent(this, binding.content, null);
        binding.accountBack.setOnClickListener(view -> finish());
        binding.accountHeader.setTextSize(21);
        binding.accountHeader.setPaddingRelative(0, 0, 0, 0);
    }

    @Override protected void onResume() {
        super.onResume();
        render();
    }

    private void render() {
        int page = getIntent().getIntExtra(PAGE, R.string.mypage_app_settings);
        binding.accountHeader.setText(page);
        binding.accountBody.removeAllViews();
        String document = getIntent().getStringExtra(DOCUMENT);
        if (document != null) {
            note(document);
            return;
        }
        if (page == R.string.mypage_location) {
            LinearLayout permissions = card(R.color.mypage_card);
            locationRows(permissions);
            LinearLayout notifications = card(R.color.mypage_card);
            row(notifications, R.string.settings_recommendations, getString(R.string.settings_recommendations_hint),
                    getString(R.string.settings_preparing), null);
            link(notifications, R.string.settings_announcements, getString(R.string.settings_announcements_hint),
                    this::openNotifications);
            note(getString(R.string.settings_location_note));
        } else if (page == R.string.mypage_app_settings) {
            appSettings();
        } else if (page == R.string.mypage_accessibility) {
            accessibility();
        } else if (page == R.string.settings_text_size) {
            LinearLayout options = card(R.color.mypage_card);
            boolean large = AudioSettings.largeTranscript(this);
            row(options, R.string.settings_normal, null, state(!large), () -> selectTextSize(false));
            row(options, R.string.settings_large, null, state(large), () -> selectTextSize(true));
        } else if (page == R.string.mypage_storage) {
            storage();
        } else if (page == R.string.mypage_privacy) {
            LinearLayout permissions = card(R.color.mypage_card);
            locationRows(permissions);
            row(permissions, R.string.settings_notifications, getString(R.string.settings_service_notifications),
                    state(NotificationManagerCompat.from(this).areNotificationsEnabled()), this::openNotifications);
            link(permissions, R.string.settings_policy, null, () -> openLegal(R.string.settings_policy));
            note(getString(R.string.settings_location_note));
        } else if (page == R.string.mypage_help) {
            LinearLayout help = card(R.color.mypage_card);
            link(help, R.string.settings_faq, null, () -> document(R.string.settings_faq, R.string.settings_faq_body));
            link(help, R.string.settings_guide, null, () -> document(R.string.settings_guide, R.string.settings_guide_body));
            link(help, R.string.settings_report, getString(R.string.settings_report_hint), () -> email(R.string.settings_report));
            link(help, R.string.settings_contact, getString(R.string.settings_email_hint), () -> email(R.string.settings_contact));
        } else if (page == R.string.mypage_about) {
            LinearLayout info = card(R.color.mypage_card);
            row(info, R.string.settings_version, BuildConfig.VERSION_NAME, "", null);
            link(info, R.string.consent_service, null, () -> openLegal(R.string.consent_service));
            link(info, R.string.settings_policy, null, () -> openLegal(R.string.settings_policy));
            link(info, R.string.settings_licenses, null, this::openNotices);
            note(getString(R.string.settings_about_note));
        }
    }

    private void appSettings() {
        AudioSettings audio = new AudioSettings(this);
        AudioSettings.Levels current = audio.get();
        LinearLayout general = card(R.color.mypage_card);
        row(general, R.string.settings_theme, getString(R.string.settings_theme_hint), getString(R.string.settings_dark), null);
        link(general, R.string.settings_language, getString(AppLanguage.followsDevice()
                ? R.string.settings_language_system : AppLanguage.current(this).label), this::chooseLanguage);
        toggle(general, R.string.settings_narration, R.string.settings_narration_hint, current.narrationEnabled,
                () -> audio.setNarrationEnabled(!current.narrationEnabled));
        note(getString(R.string.settings_theme_note));
        note(getString(R.string.settings_language_note));
    }

    private void accessibility() {
        LinearLayout options = card(R.color.mypage_card);
        link(options, R.string.settings_text_size, getString(AudioSettings.largeTranscript(this)
                        ? R.string.settings_large : R.string.settings_normal),
                () -> open(this, R.string.settings_text_size));
        link(options, R.string.settings_contrast, getString(R.string.settings_contrast_hint),
                () -> launch(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        link(options, R.string.settings_motion, getString(R.string.settings_motion_hint),
                () -> launch(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        toggle(options, R.string.settings_captions, R.string.settings_captions_hint, AudioSettings.captionsEnabled(this),
                () -> AudioSettings.setCaptionsEnabled(this, !AudioSettings.captionsEnabled(this)));
    }

    private void storage() {
        LinearLayout options = card(R.color.mypage_card);
        link(options, R.string.settings_downloads, getString(R.string.settings_preparing),
                () -> document(R.string.settings_downloads, R.string.settings_downloads_unavailable));
        // Only the generated answer file is owned by this settings action. SDK caches may be active.
        File voiceCache = new File(getCacheDir(), "answer_voice.wav");
        String size = Formatter.formatFileSize(this, voiceCache.length());
        link(options, R.string.settings_cache, size, () -> document(R.string.settings_cache, R.string.settings_cache_hint));
        row(options, R.string.settings_wifi, getString(R.string.settings_wifi_hint), getString(R.string.settings_preparing), null);
        link(options, R.string.settings_cleanup, getString(R.string.settings_cleanup_hint), () -> {
            boolean removed = !voiceCache.exists() || voiceCache.delete();
            Toast.makeText(this, removed ? R.string.settings_cache_cleared : R.string.settings_cache_failed,
                    Toast.LENGTH_SHORT).show();
            render();
        });
        note(getString(R.string.settings_storage_note));
    }

    private void selectTextSize(boolean large) {
        AudioSettings.setLargeTranscript(this, large);
        finish();
    }

    private void locationRows(LinearLayout card) {
        row(card, R.string.settings_location_permission, getString(nearbyPermission()
                ? R.string.settings_location_allowed : R.string.settings_location_denied),
                getString(R.string.settings_open), this::openAppPermissions);
        row(card, R.string.settings_precise, getString(R.string.settings_precise_hint),
                state(hasPermission(Manifest.permission.ACCESS_FINE_LOCATION)), this::openAppPermissions);
    }

    private boolean nearbyPermission() {
        return hasPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
                || hasPermission(Manifest.permission.ACCESS_FINE_LOCATION);
    }

    private boolean hasPermission(String permission) {
        return ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED;
    }

    private void openAppPermissions() {
        launch(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", getPackageName(), null)));
    }

    private void openNotifications() {
        launch(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
    }

    private void openLegal(int title) {
        document(title, title == R.string.settings_policy ? R.string.consent_privacy_draft
                : R.string.consent_service_draft);
    }

    private void chooseLanguage() {
        LanguageChooser.show(this);
    }

    private void document(int title, int body) {
        startActivity(new Intent(this, MyPageSettingsActivity.class).putExtra(PAGE, title)
                .putExtra(DOCUMENT, getString(body)));
    }

    private void openNotices() {
        startActivity(new Intent(this, MyPageSettingsActivity.class).putExtra(PAGE, R.string.settings_licenses)
                .putExtra(DOCUMENT, readNotices()));
    }

    private String readNotices() {
        try (InputStream input = getAssets().open(NOTICES)) {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = input.read(buffer)) != -1) output.write(buffer, 0, read);
            return new String(output.toByteArray(), StandardCharsets.UTF_8);
        } catch (IOException unavailable) {
            return getString(R.string.settings_licenses_status);
        }
    }

    private void email(int subject) {
        launch(new Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:doggabimasil@gmail.com"))
                .putExtra(Intent.EXTRA_SUBJECT, getString(subject)));
    }

    private void launch(Intent intent) {
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException unavailable) {
            Toast.makeText(this, R.string.settings_no_handler, Toast.LENGTH_SHORT).show();
        }
    }

    private String state(boolean enabled) {
        return getString(enabled ? R.string.settings_on : R.string.settings_off);
    }

    private void toggle(LinearLayout parent, int title, int description, boolean enabled, Runnable change) {
        row(parent, title, getString(description), state(enabled), () -> {
            change.run();
            render();
        });
    }

    private void link(LinearLayout parent, int title, String description, Runnable action) {
        row(parent, title, description, "›", action);
    }

    private void row(LinearLayout parent, int title, String description, String value, Runnable action) {
        TextView trailing = null;
        if (!value.isEmpty()) {
            trailing = text(value, 12, value.equals(state(true)) ? R.color.accent_dokkaebi : R.color.mypage_caption);
            trailing.setPaddingRelative(dp(8), 0, 0, 0);
        }
        LinearLayout labels = rows().row(parent, 54, 0, trailing, action);
        labels.addView(text(getString(title), 14, R.color.text_primary));
        if (description != null) labels.addView(text(description, 11, R.color.mypage_caption));
    }

    private void note(String message) {
        card(R.color.mypage_profile).addView(text(message, 11, R.color.mypage_caption));
    }

    private LinearLayout card(int color) {
        return rows().card(binding.accountBody, color, 8, binding.accountBody.getChildCount() == 0 ? 0 : 14);
    }

    private TextView text(String content, int size, int color) {
        return rows().label(content, size, color);
    }

    private int dp(int value) {
        return rows().dp(value);
    }

    private kr.doggabi.masil.ui.SettingsRows rows() {
        if (rows == null) rows = new kr.doggabi.masil.ui.SettingsRows(this);
        return rows;
    }
}
