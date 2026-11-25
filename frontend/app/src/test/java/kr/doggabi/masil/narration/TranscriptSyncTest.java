package kr.doggabi.masil.narration;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

public class TranscriptSyncTest {

    private static String[] split(String text) {
        List<int[]> ranges = TranscriptSync.sentences(text);
        String[] out = new String[ranges.size()];
        for (int i = 0; i < out.length; i++) out[i] = text.substring(ranges.get(i)[0], ranges.get(i)[1]);
        return out;
    }

    @Test
    public void splitsKoreanEnglishAndChineseSentences() {
        assertArrayEquals(new String[]{"어서 오시오.", "여기는 의릉이오.", "나는 경종이오."},
                split("어서 오시오. 여기는 의릉이오.\n\n나는 경종이오."));
        // 닫는 따옴표는 앞 문장에 붙는다(대본에 실제로 있는 형태).
        assertArrayEquals(new String[]{"I named it “Simu.”", "Then I lived here."}, split("I named it “Simu.” Then I lived here."));
        assertArrayEquals(new String[]{"Welcome, my guest.", "This is Uireung."}, split("Welcome, my guest. This is Uireung."));
        assertArrayEquals(new String[]{"欢迎。", "这里是懿陵！", "你好吗？"}, split("欢迎。这里是懿陵！你好吗？"));
        // 숫자 사이의 점(1.5)은 문장을 끊지 않는다.
        assertArrayEquals(new String[]{"약 1.5배 빠르게 들을 수 있소."}, split("약 1.5배 빠르게 들을 수 있소."));
    }

    @Test
    public void sentenceBoundariesFollowTheLongerPauses() {
        // 세 문장, 문장 안의 짧은 쉼(100ms)과 문장 사이의 긴 쉼(700ms).
        String text = "가나다라마바사. 아자차카. 타파하가나다라마바사아자.";
        long[][] speech = {{0, 1000}, {1100, 2000}, {2700, 3600}, {4300, 5200}, {5300, 6200}, {6300, 7400}};
        TranscriptSync sync = TranscriptSync.build(text, speech);
        assertArrayEquals(new long[]{0, 2700, 4300}, sync.starts);
        assertEquals(0, sync.indexAt(0));
        assertEquals(0, sync.indexAt(2400));
        assertEquals(1, sync.indexAt(2600)); // 시작 200ms 전부터 밝힌다
        assertEquals(2, sync.indexAt(7000));
    }

    @Test
    public void fewerPausesThanSentencesFallsBackToTextLength() {
        TranscriptSync sync = TranscriptSync.build("하나. 둘둘. 셋셋셋.", new long[][]{{1000, 7000}});
        assertEquals(3, sync.starts.length);
        assertEquals(1000, sync.starts[0]);
        assertTrue(sync.starts[1] < sync.starts[2]);
    }

    @Test
    public void nothingToAlignWithoutSpeech() {
        assertNull(TranscriptSync.build("하나.", null));
        assertNull(TranscriptSync.build("하나.", new long[0][]));
    }
}
