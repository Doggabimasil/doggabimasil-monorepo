package kr.doggabi.masil.collection;

import androidx.annotation.DrawableRes;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;

import kr.doggabi.masil.R;
import kr.doggabi.masil.collection.CollectionModels.Slot;

/**
 * 도감 화면의 장소별 그림·문구. 사진·인물 그림은 지도·해설 화면과 같은 앱 리소스를 쓴다
 * (사진 출처는 SiteArtwork.credit). 서버가 주지 않는 값만 여기 둔다.
 */
final class CollectionArt {

    /** 서버에 닿지 못할 때(비로그인·서버 없음)도 3칸을 보여 주기 위한 첫 출시 장소. 순서 = 도감 번호. */
    private static final String[][] FIRST_RELEASE = {
            {"JEONGNEUNG", "정릉", "신덕왕후", "JEONGNEUNG-01", "도성 밖으로 옮겨진 능"},
            {"UIREUNG", "의릉", "경종", "UIREUNG-01", "위아래로 놓인 두 봉분"},
            {"SIMWOOJANG", "심우장", "한용운", "SIMWOOJANG-01", "북쪽을 향한 집"},
    };

    private CollectionArt() {
    }

    static List<Slot> offlineSlots() {
        List<Slot> slots = new ArrayList<>();
        for (String[] s : FIRST_RELEASE) {
            slots.add(new Slot(s[0], s[1], s[2], s[3], s[4], false, null, false));
        }
        return slots;
    }

    /** 도감 카드 번호 (No.01 …). 모르는 장소는 0. */
    static int number(String siteId) {
        for (int i = 0; i < FIRST_RELEASE.length; i++) {
            if (FIRST_RELEASE[i][0].equals(siteId)) return i + 1;
        }
        return 0;
    }

    @DrawableRes
    static int photo(String siteId) {
        if ("JEONGNEUNG".equals(siteId)) return R.drawable.site_jeongneung;
        if ("UIREUNG".equals(siteId)) return R.drawable.site_uireung;
        return R.drawable.site_simwoojang;
    }

    @DrawableRes
    static int persona(String siteId) {
        if ("JEONGNEUNG".equals(siteId)) return R.drawable.persona_sindeok;
        if ("UIREUNG".equals(siteId)) return R.drawable.persona_gyeongjong;
        return R.drawable.persona_han;
    }

    static String subtitle(android.content.Context context, String siteId) {
        return kr.doggabi.masil.map.SiteArtwork.subtitle(context, siteId);
    }

    /** "2026-11-04T05:12:00Z" → 기기 시간대 기준 "11.4" (도깨비불 칸 아래). */
    static String shortDate(String isoInstant) {
        ZonedDateTime t = local(isoInstant);
        return t == null ? "" : t.getMonthValue() + "." + t.getDayOfMonth();
    }

    /** → "11월 4일" (카드, 한국어). */
    static String monthDay(String isoInstant) {
        return monthDay(isoInstant, "M월 d일", java.util.Locale.KOREAN);
    }

    /** → 화면 언어의 날짜: "11월 4일" · "November 4" · "11月4日". */
    static String monthDay(android.content.Context context, String isoInstant) {
        return monthDay(isoInstant, context.getString(R.string.collection_month_day_pattern),
                kr.doggabi.masil.auth.AppLanguage.current(context).speechLocale());
    }

    static String monthDay(String isoInstant, String pattern, java.util.Locale locale) {
        ZonedDateTime t = local(isoInstant);
        return t == null ? "" : java.time.format.DateTimeFormatter.ofPattern(pattern, locale).format(t);
    }

    /** → "2026.11.04" (상세 배지). */
    static String fullDate(String isoInstant) {
        ZonedDateTime t = local(isoInstant);
        return t == null ? "" : String.format(java.util.Locale.ROOT, "%d.%02d.%02d",
                t.getYear(), t.getMonthValue(), t.getDayOfMonth());
    }

    private static ZonedDateTime local(String isoInstant) {
        if (isoInstant == null) return null;
        try {
            return Instant.parse(isoInstant).atZone(ZoneId.systemDefault());
        } catch (RuntimeException e) {
            return null;
        }
    }
}
