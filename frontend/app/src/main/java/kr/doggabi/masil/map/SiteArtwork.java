package kr.doggabi.masil.map;
import kr.doggabi.masil.R;

/** Local Figma media, keyed by stable site ID; these fields are not supplied by the API. */
public final class SiteArtwork {
    static int photo(String id) {
        if ("JEONGNEUNG".equals(id)) return R.drawable.site_jeongneung;
        if ("UIREUNG".equals(id)) return R.drawable.site_uireung;
        return R.drawable.site_simwoojang;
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
