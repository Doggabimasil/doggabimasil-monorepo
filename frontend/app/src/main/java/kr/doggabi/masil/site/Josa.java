package kr.doggabi.masil.site;

/** 인물 이름 뒤 조사(이/가, 과/와)를 받침 유무로 고른다. 예: 신덕왕후가, 한용운이. */
public final class Josa {
    private Josa() {}

    public static String pick(String word, String withBatchim, String withoutBatchim) {
        if (word == null || word.isEmpty()) return withoutBatchim;
        char last = word.charAt(word.length() - 1);
        if (last < 0xAC00 || last > 0xD7A3) return withoutBatchim;
        return (last - 0xAC00) % 28 != 0 ? withBatchim : withoutBatchim;
    }
}
