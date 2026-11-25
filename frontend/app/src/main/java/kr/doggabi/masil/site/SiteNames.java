package kr.doggabi.masil.site;

import android.content.Context;

import androidx.annotation.StringRes;

import kr.doggabi.masil.R;
import kr.doggabi.masil.auth.AppLanguage;

/**
 * 화면에 보여 줄 장소·인물 이름.
 * 서버는 이름을 한국어로 준다. 한국어 화면에서는 그 이름을 그대로 쓰고, 다른 언어 화면에서는 앱이 가진
 * 번역 이름(values-xx/site_names.xml)을 쓴다. 앱이 모르는 장소는 서버가 준 이름을 그대로 보여 준다.
 * 새 장소는 아래 두 표에 한 줄씩, 새 언어는 values-xx/site_names.xml만 추가하면 된다.
 */
public final class SiteNames {

    private SiteNames() {
    }

    /** 장소 이름. 예: 정릉 → Jeongneung · 贞陵. */
    public static String site(Context context, String siteId, String serverName) {
        return pick(context, siteRes(siteId), serverName);
    }

    /** 이야기를 들려주는 인물 이름. 예: 경종 → King Gyeongjong · 景宗. */
    public static String persona(Context context, String siteId, String serverName) {
        return pick(context, personaRes(siteId), serverName);
    }

    @StringRes
    static int siteRes(String siteId) {
        if ("JEONGNEUNG".equals(siteId)) return R.string.site_name_jeongneung;
        if ("UIREUNG".equals(siteId)) return R.string.site_name_uireung;
        if ("SIMWOOJANG".equals(siteId)) return R.string.site_name_simwoojang;
        return 0;
    }

    @StringRes
    static int personaRes(String siteId) {
        if ("JEONGNEUNG".equals(siteId)) return R.string.persona_name_jeongneung;
        if ("UIREUNG".equals(siteId)) return R.string.persona_name_uireung;
        if ("SIMWOOJANG".equals(siteId)) return R.string.persona_name_simwoojang;
        return 0;
    }

    private static String pick(Context context, @StringRes int translated, String serverName) {
        boolean named = serverName != null && !serverName.trim().isEmpty();
        if (translated == 0) return named ? serverName : "";
        if (named && AppLanguage.current(context) == AppLanguage.KOREAN) return serverName;
        return context.getString(translated);
    }
}
