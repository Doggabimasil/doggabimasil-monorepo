package kr.doggabi.masil.map;
import kr.doggabi.masil.R;

/** Local Figma media, keyed by stable site ID; these fields are not supplied by the API. */
public final class SiteArtwork {
    /** App-authored schematic symbols, separate from licensed site photographs. */
    static int marker(String id) {
        if ("JEONGNEUNG".equals(id)) return R.drawable.map_landmark_jeongneung;
        if ("UIREUNG".equals(id)) return R.drawable.map_landmark_uireung;
        if ("SIMWOOJANG".equals(id)) return R.drawable.map_landmark_simwoojang;
        return R.drawable.map_pin_flame;
    }
    /** 장소 한 줄 소개. 앱이 모르는 장소는 0. 문구는 values-xx/site_names.xml. */
    private static int intro(String id) {
        if ("JEONGNEUNG".equals(id)) return R.string.site_intro_jeongneung;
        if ("UIREUNG".equals(id)) return R.string.site_intro_uireung;
        if ("SIMWOOJANG".equals(id)) return R.string.site_intro_simwoojang;
        return 0;
    }
    private static String category(android.content.Context context, kr.doggabi.masil.site.Site site) {
        return context.getString("ROYAL_TOMB".equals(site.categoryCode)
                ? R.string.site_category_royal_tomb : R.string.site_category_historic_space);
    }
    /** 목록·미리보기의 둘째 줄: 한 줄 소개 · 지역. */
    static String subtitle(android.content.Context context, kr.doggabi.masil.site.Site site) {
        int intro = intro(site.siteId);
        if (intro == 0) return category(context, site);
        return context.getString(intro) + " · " + context.getString(R.string.site_district);
    }
    /** 상세 화면의 둘째 줄: 한 줄 소개 · 주소. */
    static String detailSubtitle(android.content.Context context, kr.doggabi.masil.site.Site site) {
        int intro = intro(site.siteId);
        return (intro == 0 ? category(context, site) : context.getString(intro))
                + " · " + displayAddress(context, site.siteId);
    }
    /** 화면에 보여 주는 주소(화면 언어). */
    static String displayAddress(android.content.Context context, String id) {
        if ("JEONGNEUNG".equals(id)) return context.getString(R.string.site_address_jeongneung);
        if ("UIREUNG".equals(id)) return context.getString(R.string.site_address_uireung);
        if ("SIMWOOJANG".equals(id)) return context.getString(R.string.site_address_simwoojang);
        return context.getString(R.string.site_address_unknown);
    }
    /** 길찾기·지도 검색에 넘기는 주소. 국내 지도 앱이 알아듣도록 언어와 상관없이 한국어다. 화면에는 displayAddress를 쓴다. */
    static String address(String id) {
        if ("JEONGNEUNG".equals(id)) return "서울 성북구 아리랑로19길 116";
        if ("UIREUNG".equals(id)) return "서울 성북구 화랑로32길 146-20";
        if ("SIMWOOJANG".equals(id)) return "서울 성북구 성북로29길 24";
        return "주소 확인 중";
    }
    public static int photo(String id) {
        if ("JEONGNEUNG".equals(id)) return R.drawable.site_jeongneung;
        if ("UIREUNG".equals(id)) return R.drawable.site_uireung;
        return R.drawable.site_simwoojang;
    }
    /** 저장한 유적지 목록의 설명: 지역, 줄을 바꿔 한 줄 소개. */
    public static String description(android.content.Context context, String id) {
        int intro = intro(id);
        return intro == 0 ? "" : context.getString(R.string.site_district) + "\n" + context.getString(intro);
    }
    static int persona(String id) {
        if ("JEONGNEUNG".equals(id)) return R.drawable.persona_sindeok;
        if ("UIREUNG".equals(id)) return R.drawable.persona_gyeongjong;
        return R.drawable.persona_han;
    }
    /** 장소 사진의 저작자·이용 조건(HTML). 저작자 이름과 이용 조건 이름은 원문 그대로 둔다. */
    public static String credit(android.content.Context context, String id) {
        String author, license, original, terms;
        if ("JEONGNEUNG".equals(id)) {
            author = "EO, TAE-SU"; license = "CC BY-SA 4.0";
            original = "https://commons.wikimedia.org/wiki/File:Jeongneung_fullview2.jpg"; terms = "https://creativecommons.org/licenses/by-sa/4.0/";
        } else if ("UIREUNG".equals(id)) {
            author = context.getString(R.string.photo_author_cha); license = context.getString(R.string.photo_license_kogl1);
            original = "https://commons.wikimedia.org/wiki/File:서울_의릉_경종_능침.jpg"; terms = "https://www.kogl.or.kr/info/licenseType1.do";
        } else {
            author = "Jeon Han · Korea.net / Korean Culture and Information Service"; license = "CC BY-SA 2.0";
            original = "https://commons.wikimedia.org/wiki/File:Simujang_20150127_02_(16199373919).jpg"; terms = "https://creativecommons.org/licenses/by-sa/2.0/";
        }
        String site = kr.doggabi.masil.site.SiteNames.site(context, id, null);
        return context.getString(R.string.photo_credit_line, site, author, license) + "<br>" + context.getString(R.string.photo_credit_cropped)
                + "<br><a href='" + original + "'>" + context.getString(R.string.photo_credit_original) + "</a> · <a href='" + terms + "'>"
                + context.getString(R.string.photo_credit_terms) + "</a>";
    }
    /** 도감의 장소 한 줄 소개(목록의 둘째 줄과 같은 문구). */
    public static String subtitle(android.content.Context context, String siteId) {
        int intro = intro(siteId);
        String district = context.getString(R.string.site_district);
        return intro == 0 ? district : context.getString(intro) + " · " + district;
    }
}
