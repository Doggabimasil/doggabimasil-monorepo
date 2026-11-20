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
    static String subtitle(kr.doggabi.masil.site.Site site) {
        if ("JEONGNEUNG".equals(site.siteId)) return "신덕왕후가 잠든 곳 · 서울 성북구";
        if ("UIREUNG".equals(site.siteId)) return "경종·선의왕후의 왕릉 · 서울 성북구";
        if ("SIMWOOJANG".equals(site.siteId)) return "만해 한용운이 살던 집 · 서울 성북구";
        return site.categoryLabel();
    }
    static String detailSubtitle(kr.doggabi.masil.site.Site site) {
        return subtitle(site).replace(" · 서울 성북구", "") + " · " + address(site.siteId);
    }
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
    public static String description(String id) {
        if ("JEONGNEUNG".equals(id)) return "서울 성북구\n신덕왕후가 잠든 곳";
        if ("UIREUNG".equals(id)) return "서울 성북구\n경종·선의왕후의 왕릉";
        if ("SIMWOOJANG".equals(id)) return "서울 성북구\n만해 한용운이 살던 집";
        return "";
    }
    static int persona(String id) {
        if ("JEONGNEUNG".equals(id)) return R.drawable.persona_sindeok;
        if ("UIREUNG".equals(id)) return R.drawable.persona_gyeongjong;
        return R.drawable.persona_han;
    }
    public static String credit(String id) {
        if ("JEONGNEUNG".equals(id)) return "정릉 사진: EO, TAE-SU · CC BY-SA 4.0<br>앱에서는 화면에 맞춰 잘라 표시합니다.<br>"
                + "<a href='https://commons.wikimedia.org/wiki/File:Jeongneung_fullview2.jpg'>원본·저작자</a> · <a href='https://creativecommons.org/licenses/by-sa/4.0/'>이용 조건</a>";
        if ("UIREUNG".equals(id)) return "의릉 사진: 문화재청 · 공공누리 제1유형<br>앱에서는 화면에 맞춰 잘라 표시합니다.<br>"
                + "<a href='https://commons.wikimedia.org/wiki/File:서울_의릉_경종_능침.jpg'>원본·저작자</a> · <a href='https://www.kogl.or.kr/info/licenseType1.do'>이용 조건</a>";
        return "심우장 사진: Jeon Han · Korea.net / Korean Culture and Information Service · CC BY-SA 2.0<br>앱에서는 화면에 맞춰 잘라 표시합니다.<br>"
                + "<a href='https://commons.wikimedia.org/wiki/File:Simujang_20150127_02_(16199373919).jpg'>원본·저작자</a> · <a href='https://creativecommons.org/licenses/by-sa/2.0/'>이용 조건</a>";
    }
}
