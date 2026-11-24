package kr.doggabi.masil.site;

import android.content.Context;

import java.util.HashMap;
import java.util.Map;

import kr.doggabi.masil.R;

/**
 * 서버·데이터가 주는 한국어 장소·시설 이름을 화면 언어에 맞춰 보여 준다.
 * 한국어 화면은 그대로 둔다. 영어·중국어 화면에서 정릉·의릉·심우장은 "Jeongneung (정릉)"·"贞陵 (정릉)"처럼
 * 번역 뒤에 한국어를 괄호로 붙이고, 지도 안 시설 이름은 번역만 보여 준다
 * (values-en·values-zh-rCN/place_names.xml). 표에 없는 이름은 그대로 둔다.
 */
public final class PlaceNames {

    private static final Map<String, Integer> NAMES = new HashMap<>();

    static {
        NAMES.put("정릉", R.string.place_jeongneung);
        NAMES.put("의릉", R.string.place_uireung);
        NAMES.put("심우장", R.string.place_simwoojang);
        NAMES.put("경종왕릉", R.string.place_gyeongjong_tomb);
        NAMES.put("선의왕후릉", R.string.place_seonui_tomb);
        NAMES.put("금천교", R.string.place_geumcheongyo);
        NAMES.put("능침", R.string.place_burial_mound);
        NAMES.put("매표소", R.string.place_ticket_office);
        NAMES.put("북정마을 쉼터", R.string.place_bukjeong_rest);
        NAMES.put("비각", R.string.place_stele_pavilion);
        NAMES.put("와룡공원입구 화장실", R.string.place_waryong_restroom);
        NAMES.put("의릉 역사문화관", R.string.place_uireung_hall);
        NAMES.put("정자각", R.string.place_jeongjagak);
        NAMES.put("홍살문", R.string.place_hongsalmun);
        NAMES.put("화장실", R.string.place_restroom);
    }

    private PlaceNames() {
    }

    /** 화면 언어에 맞춘 이름. context는 화면(Activity·Fragment)의 것을 쓴다. */
    public static String of(Context context, String koreanName) {
        if (context == null || koreanName == null) return koreanName;
        Integer res = NAMES.get(koreanName.trim());
        return res == null ? koreanName : context.getString(res);
    }

    /** 좁은 칸용: 한국어 괄호를 다음 줄로 내린다(예: Jeongneung 다음 줄에 (정릉)). 한국어 화면은 그대로. */
    public static String stacked(Context context, String koreanName) {
        String name = of(context, koreanName);
        return name == null ? null : name.replace(" (", "\n(").replace("（", "\n（");
    }

    /** 표에 등록된 한국어 이름(테스트용). */
    static java.util.Set<String> known() {
        return NAMES.keySet();
    }
}
