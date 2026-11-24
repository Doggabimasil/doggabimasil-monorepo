package kr.doggabi.masil.auth;

import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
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
import com.google.firebase.auth.FirebaseUser;
import org.json.JSONException;

import kr.doggabi.masil.R;
import kr.doggabi.masil.bookmark.BookmarkApi;
import kr.doggabi.masil.bookmark.SavedSitesActivity;
import androidx.fragment.app.FragmentActivity;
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

    /** 계정 관리 화면에 로그인 없이 들어온 경우의 안내(MVP Figma 161:3012). 설정 탭은 settingsForGuest를 쓴다. */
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

    /**
     * 설정 탭 — 로그인하지 않은 상태(2026-11-24 결정: 설정은 로그인 없이 쓴다).
     * 계정이 있어야 하는 줄(저장한 장소·계정 관리)은 누르면 prompt로 로그인을 안내하고, 나머지는 그대로 열린다.
     */
    void settingsForGuest(Runnable login, java.util.function.IntConsumer prompt) {
        reset(false);
        LinearLayout account = card(R.color.mypage_profile, 14);
        append(account, heading(activity.getString(R.string.mypage_guest_title), 17), 0);
        append(account, label(activity.getString(R.string.mypage_guest_caption), 12, R.color.mypage_caption), 4);
        append(account, primary(R.string.mypage_guest_button, R.color.mypage_login, login), 12);
        settingsList(label(activity.getString(R.string.mypage_saved_guest), 11, R.color.mypage_caption),
                () -> prompt.accept(R.string.mypage_saved_login_required),
                R.string.login_required_dialog_title, () -> prompt.accept(R.string.account_login_required));
    }

    /** 설정 탭 — 회원 정보를 확인하는 동안. 계정과 무관한 설정은 바로 쓸 수 있다. */
    void settingsChecking() {
        reset(false);
        LinearLayout account = card(R.color.mypage_profile, 14);
        append(account, label(activity.getString(R.string.account_checking_member), 14, R.color.mypage_caption), 0);
        settingsList(label(activity.getString(R.string.mypage_saved_loading), 11, R.color.mypage_caption), () -> { },
                R.string.mypage_manage_caption, () -> { });
    }

    /** 설정 탭 — 로그인은 했지만 회원 정보를 불러오지 못했을 때. 알림과 다시 시도만 위에 두고 설정은 그대로 둔다. */
    void settingsUnavailable(@StringRes int message, Runnable retry, Runnable saved, Runnable manage) {
        reset(false);
        LinearLayout account = card(R.color.mypage_profile, 14);
        append(account, label(activity.getString(message), 14, R.color.text_primary), 0);
        append(account, primary(R.string.mypage_retry, R.color.mypage_login, retry), 12);
        settingsList(label(activity.getString(R.string.mypage_saved_unavailable), 11, R.color.mypage_caption), saved,
                R.string.mypage_manage_caption, manage);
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

    void member(MemberApi.Member member, FirebaseUser user, Runnable manage) {
        reset(false);
        LinearLayout profile = card(R.color.mypage_profile, 14);
        append(profile, heading(activity.getString(R.string.mypage_greeting, member.nickname), 17), 0);
        if (member.meetingDays > 0) {
            append(profile, label(activity.getString(R.string.mypage_meeting_days, member.meetingDays),
                    11, R.color.mypage_caption), 0);
        }
        TextView savedCount = label(activity.getString(R.string.mypage_saved_loading), 11, R.color.mypage_caption);
        settingsList(savedCount, () -> activity.startActivity(new Intent(activity, SavedSitesActivity.class)),
                R.string.mypage_manage_caption, manage);
        BookmarkApi.list(user, result -> {
            if (AuthSession.currentUser(activity) != user) return;
            savedCount.setText(result.ok() ? activity.getString(R.string.mypage_saved_count, result.value.size())
                    : activity.getString(R.string.mypage_saved_unavailable));
        });
    }

    /** 계정 카드 아래에 오는 줄들. 로그인 여부와 관계없이 같은 순서로 보여 준다. */
    private void settingsList(TextView savedCaption, Runnable saved, @StringRes int manageCaption, Runnable manage) {
        LinearLayout savedCard = card(R.color.mypage_card, 10);
        row(savedCard, R.string.bookmark_title, savedCaption, R.color.text_primary, 48, saved);

        LinearLayout settings = card(R.color.mypage_card, 10);
        // 화면 언어는 이 화면에서 바로 바꾼다(앱 설정 안에도 같은 항목이 있다).
        TextView language = label(activity.getString(AppLanguage.followsDevice()
                ? R.string.settings_language_system : AppLanguage.current(activity).label), 11, R.color.mypage_caption);
        row(settings, R.string.settings_language, language, R.color.text_primary, 60, () -> LanguageChooser.show(activity));
        settingsRow(settings, R.string.mypage_location, R.string.mypage_location_caption);
        settingsRow(settings, R.string.mypage_app_settings, R.string.mypage_app_settings_caption);
        settingsRow(settings, R.string.mypage_accessibility, R.string.mypage_accessibility_caption);
        settingsRow(settings, R.string.mypage_storage, R.string.mypage_storage_caption);
        settingsRow(settings, R.string.mypage_privacy, R.string.mypage_privacy_caption);
        settingsRow(settings, R.string.mypage_help, R.string.mypage_help_caption);
        settingsRow(settings, R.string.mypage_about, R.string.mypage_about_caption);
        row(settings, R.string.mypage_manage, manageCaption, R.color.text_primary, manage);
    }

    TextView manage(MemberApi.Member member, String email, Runnable logout, Runnable delete) {
        reset(true);
        binding.accountHeader.setPaddingRelative(0, 0, 0, 0);
        LinearLayout account = card(R.color.mypage_card, 8);
        row(account, R.string.mypage_edit_profile, label(activity.getString(R.string.mypage_edit_profile_caption),
                11, R.color.mypage_caption), R.color.text_primary, 54, () ->
                activity.startActivity(new Intent(activity, MemberProfileActivity.class)));
        row(account, R.string.mypage_linked, label(activity.getString(R.string.mypage_linked_caption),
                11, R.color.mypage_caption), R.color.text_primary, 54, () ->
                MyPageSettingsActivity.openLinkedAccount(activity, activity.getString(R.string.account_member_info,
                                activity.getString(AuthSession.PROVIDER_GOOGLE.equals(member.provider)
                                        ? R.string.mypage_google : R.string.mypage_email),
                                email == null ? "" : email)));
        row(account, R.string.logout, null, R.color.text_primary, 54, logout);
        return row(account, R.string.account_delete, label(activity.getString(R.string.mypage_delete_caption),
                11, R.color.mypage_caption), R.color.mypage_destructive, 54, delete);
    }

    private void reset(boolean management) {
        binding.accountBody.removeAllViews();
        binding.accountBody.setGravity(Gravity.TOP);
        ((View) binding.accountBody.getParent()).scrollTo(0, 0);
        binding.accountHeader.setText(management ? R.string.mypage_manage : R.string.mypage_title);
        binding.accountHeader.setTextSize(management ? 21 : 26);
        binding.accountHeader.setPaddingRelative(dp(16), 0, 0, 0);
    }

    private void settingsRow(LinearLayout parent, @StringRes int title, @StringRes int subtitle) {
        row(parent, title, subtitle, R.color.text_primary,
                () -> MyPageSettingsActivity.open(activity, title));
    }

    private TextView row(LinearLayout parent, @StringRes int title, @StringRes int subtitle,
                         @ColorRes int color, Runnable action) {
        TextView caption = subtitle == 0 ? null : label(activity.getString(subtitle), 11, R.color.mypage_caption);
        return row(parent, title, caption, color, 60, action);
    }

    private TextView row(LinearLayout parent, @StringRes int title, TextView subtitle,
                         @ColorRes int color, int height, Runnable action) {
        LinearLayout row = new LinearLayout(activity);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(height));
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
        if (subtitle != null) {
            append(column, subtitle, 2);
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

    private int dp(int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }
}
