package kr.doggabi.masil.map;

import kr.doggabi.masil.R;

/** Subject-checked local photographs; no unrelated image fallback. */
final class HeritagePointArtwork {
    static int photo(String pointId) {
        if ("JEONGNEUNG-HONGSALMUN".equals(pointId)) return R.drawable.point_hongsalmun;
        if ("JEONGNEUNG-JEONGJAGAK".equals(pointId)) return R.drawable.point_jeongjagak;
        return 0;
    }

    static String credit(android.content.Context context, String pointId) {
        if (photo(pointId) == 0) return "";
        String file = "JEONGNEUNG-HONGSALMUN".equals(pointId)
                ? "Jeongneung_Hongsalmun.jpg" : "Jeongneung_Jeongjagak.jpg";
        return context.getString(R.string.map_credit_photo) + " <a href=\"https://commons.wikimedia.org/wiki/File:" + file + "\">EO, TAE-SU</a>"
                + " · <a href=\"https://creativecommons.org/licenses/by-sa/4.0/\">CC BY-SA 4.0</a>";
    }
}
