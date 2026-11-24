package kr.doggabi.masil.auth;

import android.app.Activity;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import kr.doggabi.masil.R;

/**
 * 화면 언어를 고르는 창. 시작 화면, 비회원 마이페이지, 앱 설정에서 같이 쓴다.
 * 목록은 AppLanguage 표에서 만들고 언어 이름은 그 언어로 보여 주므로, 지금 화면 글자를 못 읽어도 고를 수 있다.
 */
public final class LanguageChooser {

    private LanguageChooser() {
    }

    /** 기기 언어 따르기와 지원 언어 중에서 고른다. 고르면 열린 화면이 그 언어로 다시 그려진다. */
    public static void show(Activity activity) {
        AppLanguage[] languages = AppLanguage.values();
        String[] labels = new String[languages.length + 1];
        labels[0] = activity.getString(R.string.settings_language_system);
        for (int i = 0; i < languages.length; i++) labels[i + 1] = activity.getString(languages[i].label);
        int checked = AppLanguage.followsDevice() ? 0 : AppLanguage.current(activity).ordinal() + 1;
        new MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.settings_language_choose)
                .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                    dialog.dismiss();
                    if (which == checked) return;
                    if (which == 0) AppLanguage.followDevice();
                    else languages[which - 1].apply();
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }
}
