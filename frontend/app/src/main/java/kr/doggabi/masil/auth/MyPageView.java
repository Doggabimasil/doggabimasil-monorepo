package kr.doggabi.masil.auth;

import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.ColorRes;
import androidx.annotation.StringRes;
import androidx.core.content.res.ResourcesCompat;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import kr.doggabi.masil.R;
import kr.doggabi.masil.bookmark.SavedSitesActivity;
import androidx.fragment.app.FragmentActivity;
import kr.doggabi.masil.narration.NarrationActivity;
import kr.doggabi.masil.databinding.ActivityAccountSettingsBinding;

final class MyPageView {
    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
    private final FragmentActivity activity;
    private final ActivityAccountSettingsBinding binding;

    MyPageView(FragmentActivity activity, ActivityAccountSettingsBinding binding) {
        this.activity = activity;
        this.binding = binding;
    }

    void guest(Runnable login) {
        reset(false);
        binding.accountHeader.setTextSize(21);
        binding.accountBody.setGravity(Gravity.CENTER);
        TextView title = heading(activity.getString(R.string.login_required_dialog_title), 21);
        title.setGravity(Gravity.CENTER);
        append(binding.accountBody, title, 0);
        TextView body = label(activity.getString(R.string.mypage_guest_body), 14, R.color.mypage_caption);
        body.setGravity(Gravity.CENTER);
        append(binding.accountBody, body, 12);
        MaterialButton button = primary(R.string.mypage_guest_button, R.color.mypage_login, login);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH, WRAP);
        params.setMargins(dp(16), dp(12), dp(16), 0);
        binding.accountBody.addView(button, params);
        TextView hint = label(activity.getString(R.string.mypage_guest_caption), 11, R.color.mypage_caption);
        hint.setGravity(Gravity.CENTER);
        append(binding.accountBody, hint, 10);
    }

    void message(@StringRes int message, Runnable retry) {
        reset(false);
        binding.accountBody.setGravity(Gravity.CENTER);
        TextView text = heading(activity.getString(message), 21);
        text.setGravity(Gravity.CENTER);
        append(binding.accountBody, text, 0);
        if (retry != null) {
            append(binding.accountBody, primary(R.string.mypage_retry, R.color.mypage_login, retry), 16);
        }
    }

    void member(MemberApi.Member member, Runnable manage) {
        reset(false);
        LinearLayout profile = card(R.color.mypage_profile, 14);
        append(profile, heading(activity.getString(R.string.mypage_greeting, member.nickname), 17), 0);
        append(profile, label(activity.getString(R.string.mypage_profile_label), 11, R.color.mypage_caption), 3);

        LinearLayout quota = card(R.color.mypage_card, 16);
        append(quota, heading(activity.getString(R.string.mypage_quota), 15), 0);
        TextView balance = heading(activity.getString(R.string.mypage_quota_unavailable), 22);
        balance.setTextColor(activity.getColor(R.color.accent_dokkaebi));
        append(quota, balance, 8);
        append(quota, label(activity.getString(R.string.mypage_pass_caption), 11, R.color.mypage_caption), 8);
        append(quota, primary(R.string.mypage_pass, R.color.accent_dokkaebi, () -> pending(R.string.mypage_pass)), 8);

        LinearLayout saved = card(R.color.mypage_card, 0);
        row(saved, R.string.bookmark_title, R.string.bookmark_subtitle, R.color.text_primary,
                () -> activity.startActivity(new Intent(activity, SavedSitesActivity.class)));
        row(saved, R.string.mypage_collection, R.string.mypage_collection_caption, R.color.text_primary,
                () -> {
                    if (activity instanceof NarrationActivity home) home.selectHomeTab(NarrationActivity.TAB_COLLECTION);
                    else activity.startActivity(kr.doggabi.masil.HomeActivity.openCollection(activity));
                });

        append(binding.accountBody, label(activity.getString(R.string.mypage_settings), 14, R.color.mypage_caption), 13);
        LinearLayout settings = card(R.color.mypage_card, 8);
        row(settings, R.string.mypage_location, R.string.mypage_location_caption, R.color.text_primary, this::openAppSettings);
        pendingRow(settings, R.string.mypage_app_settings, R.string.mypage_app_settings_caption);
        pendingRow(settings, R.string.mypage_accessibility, R.string.mypage_accessibility_caption);
        pendingRow(settings, R.string.mypage_storage, R.string.mypage_storage_caption);
        row(settings, R.string.mypage_privacy, R.string.mypage_privacy_caption, R.color.text_primary, this::openAppSettings);
        pendingRow(settings, R.string.mypage_help, R.string.mypage_help_caption);
        row(settings, R.string.mypage_about, R.string.mypage_about_caption, R.color.text_primary, this::openAbout);
        row(settings, R.string.mypage_manage, R.string.mypage_manage_caption, R.color.text_primary, manage);
    }

    TextView manage(MemberApi.Member member, String email, Runnable logout, Runnable delete) {
        reset(true);
        LinearLayout account = card(R.color.mypage_card, 8);
        pendingRow(account, R.string.mypage_edit_profile, R.string.mypage_edit_profile_caption);
        row(account, R.string.mypage_linked, R.string.mypage_linked_caption, R.color.text_primary, () ->
                new MaterialAlertDialogBuilder(activity)
                        .setTitle(R.string.mypage_linked)
                        .setMessage(activity.getString(R.string.account_member_info,
                                activity.getString(AuthSession.PROVIDER_GOOGLE.equals(member.provider)
                                        ? R.string.mypage_google : R.string.mypage_email),
                                email == null ? "" : email))
                        .setPositiveButton(android.R.string.ok, null).show());
        row(account, R.string.logout, 0, R.color.text_primary, logout);
        return row(account, R.string.account_delete, R.string.mypage_delete_caption, R.color.mypage_destructive, delete);
    }

    private void reset(boolean management) {
        binding.accountBody.removeAllViews();
        binding.accountBody.setGravity(Gravity.TOP);
        ((View) binding.accountBody.getParent()).scrollTo(0, 0);
        binding.accountHeader.setText(management ? R.string.mypage_manage : R.string.mypage_title);
        binding.accountHeader.setTextSize(management ? 21 : 26);
    }

    private void pendingRow(LinearLayout parent, @StringRes int title, @StringRes int subtitle) {
        row(parent, title, subtitle, R.color.text_primary, () -> pending(title));
    }

    private TextView row(LinearLayout parent, @StringRes int title, @StringRes int subtitle,
                         @ColorRes int color, Runnable action) {
        LinearLayout row = new LinearLayout(activity);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(54));
        row.setPadding(0, dp(6), 0, dp(6));
        android.util.TypedValue selectable = new android.util.TypedValue();
        activity.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, selectable, true);
        row.setBackgroundResource(selectable.resourceId);
        row.setFocusable(true);
        row.setOnClickListener(view -> action.run());

        LinearLayout column = new LinearLayout(activity);
        column.setOrientation(LinearLayout.VERTICAL);
        row.addView(column, new LinearLayout.LayoutParams(0, WRAP, 1));
        TextView name = label(activity.getString(title), 14, color);
        append(column, name, 0);
        if (subtitle != 0) {
            append(column, label(activity.getString(subtitle), 11, R.color.mypage_caption), 3);
        }
        TextView chevron = heading("›", 17);
        chevron.setTextColor(activity.getColor(R.color.mypage_caption));
        row.addView(chevron, new LinearLayout.LayoutParams(WRAP, WRAP));
        append(parent, row, 0);
        return name;
    }

    private LinearLayout card(@ColorRes int color, int vertical) {
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(vertical), dp(16), dp(vertical));
        GradientDrawable background = new GradientDrawable();
        background.setColor(activity.getColor(color));
        background.setCornerRadius(dp(18));
        card.setBackground(background);
        append(binding.accountBody, card, 13);
        return card;
    }

    private MaterialButton primary(@StringRes int label, @ColorRes int color, Runnable action) {
        MaterialButton button = new MaterialButton(activity);
        button.setText(label);
        button.setTextColor(activity.getColor(R.color.mypage_background));
        button.setBackgroundTintList(ColorStateList.valueOf(activity.getColor(color)));
        button.setCornerRadius(dp(14));
        button.setMinHeight(dp(52));
        button.setOnClickListener(view -> action.run());
        return button;
    }

    private TextView heading(String text, int size) {
        TextView label = label(text, size, R.color.text_primary);
        label.setTypeface(ResourcesCompat.getFont(activity, R.font.gowun_batang_bold));
        return label;
    }

    private TextView label(String text, int size, @ColorRes int color) {
        TextView label = new TextView(activity);
        label.setText(text);
        label.setTextSize(size);
        label.setTextColor(activity.getColor(color));
        return label;
    }

    private void append(LinearLayout parent, View child, int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH, WRAP);
        params.topMargin = dp(top);
        parent.addView(child, params);
    }

    private void pending(@StringRes int title) {
        new MaterialAlertDialogBuilder(activity).setTitle(title).setMessage(R.string.mypage_pending)
                .setPositiveButton(android.R.string.ok, null).show();
    }

    private void openAppSettings() {
        activity.startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", activity.getPackageName(), null)));
    }

    private void openAbout() {
        String version;
        try {
            version = activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0).versionName;
        } catch (android.content.pm.PackageManager.NameNotFoundException ignored) {
            version = "";
        }
        new MaterialAlertDialogBuilder(activity).setTitle(R.string.mypage_about)
                .setMessage(activity.getString(R.string.mypage_version, version))
                .setPositiveButton(android.R.string.ok, null).show();
    }

    private int dp(int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }
}
