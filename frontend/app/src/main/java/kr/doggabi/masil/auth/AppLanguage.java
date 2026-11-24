package kr.doggabi.masil.auth;

import android.content.Context;

import androidx.annotation.StringRes;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.os.LocaleListCompat;

import java.util.Locale;

import kr.doggabi.masil.R;

/**
 * 앱 화면 언어(한국어·영어·중국어 간체). 선택은 AppCompat 앱별 언어로 저장되어 다시 실행해도 유지된다
 * (Android 13+는 시스템 앱 언어 설정, 그 아래는 AppLocalesMetadataHolderService가 저장).
 * 해설 음성·대본은 한국어로 제공한다.
 *
 * 언어를 추가하려면 ① 아래 표에 한 줄 ② res/values-<언어>/ 번역 ③ res/xml/locales_config.xml의 locale
 * ④ 그 언어 이름 문구(language_strings.xml)를 더한다. 나머지 화면·요청은 이 표를 따라간다
 * (frontend/README.md "화면 언어 추가").
 */
public enum AppLanguage {
    // 태그(서버 language 값과 같음), 언어 이름, 말로 묻기 인식 언어, 기기 목소리 언어
    KOREAN("ko", R.string.language_name_ko, "ko-KR", Locale.KOREAN),
    ENGLISH("en", R.string.language_name_en, "en-US", Locale.US),
    CHINESE("zh-CN", R.string.language_name_zh, "zh-CN", Locale.SIMPLIFIED_CHINESE);

    /** BCP 47 언어 태그. res/xml/locales_config.xml과 같은 값. */
    public final String tag;
    @StringRes public final int label;
    private final String speechTag;
    private final Locale speechLocale;

    AppLanguage(String tag, int label, String speechTag, Locale speechLocale) {
        this.tag = tag;
        this.label = label;
        this.speechTag = speechTag;
        this.speechLocale = speechLocale;
    }

    /** 지금 화면에 쓰는 언어. 앱별 언어를 고르지 않았으면 기기 언어를 따르고, 지원하지 않는 언어는 한국어(기본 리소스)로 본다. */
    public static AppLanguage current(Context context) {
        LocaleListCompat chosen = AppCompatDelegate.getApplicationLocales();
        Locale locale = !chosen.isEmpty() && chosen.get(0) != null ? chosen.get(0)
                : context.getResources().getConfiguration().getLocales().get(0);
        return of(locale);
    }

    /** 언어 코드가 같은 지원 언어(번체 중국어 기기도 중국어). 지원하지 않는 언어는 한국어. */
    static AppLanguage of(Locale locale) {
        if (locale == null) return KOREAN;
        for (AppLanguage value : values()) {
            if (Locale.forLanguageTag(value.tag).getLanguage().equals(locale.getLanguage())) return value;
        }
        return KOREAN;
    }

    /**
     * 인물 답변을 받을 언어. 서버 질문·음성 요청의 language 값이다.
     * 한국어는 null을 돌려주고 요청에 이 칸을 넣지 않는다(언어 칸을 모르는 이전 서버에서도 한국어 질문이 그대로 동작).
     */
    public String answerLanguage() {
        return this == KOREAN ? null : tag;
    }

    /** 서버가 알려 준 답변 언어(ko·en·zh-CN). 없거나 모르는 값은 한국어로 본다. */
    public static AppLanguage ofAnswer(String language) {
        for (AppLanguage value : values()) if (value.tag.equals(language)) return value;
        return KOREAN;
    }

    /** 말로 묻기(음성 인식)에 쓰는 언어 태그. */
    public String speechTag() {
        return speechTag;
    }

    /** 기기 목소리(TTS)로 읽을 때의 언어. */
    public Locale speechLocale() {
        return speechLocale;
    }

    /** 앱 언어를 따로 고르지 않아 기기 언어를 따르는 중인지. */
    public static boolean followsDevice() {
        return AppCompatDelegate.getApplicationLocales().isEmpty();
    }

    /** 고른 언어를 지우고 기기 언어를 따른다. 지원하지 않는 기기 언어는 한국어로 보인다. */
    public static void followDevice() {
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.getEmptyLocaleList());
    }

    /** 고른 언어를 적용한다. 열린 AppCompat 화면은 자동으로 다시 그려진다. */
    public void apply() {
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tag));
    }
}
