package kr.doggabi.masil.collection;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** 고유 청취율: 실제로 재생된 서로 다른 구간만 센다 (D11 · COLL01). */
public class ListeningTrackerTest {

    private static final long DURATION = 100_000;

    /** 해설 플레이어처럼 250ms마다 진행 신호를 보낸다 (speed배속). */
    private static void play(ListeningTracker t, long from, long to, double speed) {
        long step = Math.round(250 * speed);
        for (long p = from; p <= to; p += step) t.progress(Math.min(p, to), DURATION);
        t.progress(to, DURATION);
    }

    @Test
    public void listeningToTheEndCountsEverything() {
        ListeningTracker t = new ListeningTracker();
        play(t, 0, DURATION, 1);
        assertEquals(DURATION, t.coveredMs());
        assertEquals(100, t.percent());
        assertTrue(t.eligible());
    }

    @Test
    public void skippingToTheEndDoesNotCount() {
        ListeningTracker t = new ListeningTracker();
        play(t, 0, 10_000, 1);
        // ⟩ 15초 건너뛰기를 끝까지 반복
        for (long p = 25_000; p <= DURATION; p += 15_000) t.progress(p, DURATION);
        t.progress(DURATION, DURATION);
        assertEquals(10_000, t.coveredMs());
        assertFalse(t.eligible());
    }

    @Test
    public void relisteningTheSamePartCountsOnce() {
        ListeningTracker t = new ListeningTracker();
        play(t, 0, 50_000, 1);
        t.progress(0, DURATION); // 처음으로 되감기
        play(t, 0, 50_000, 1);
        assertEquals(50_000, t.coveredMs());
        assertFalse(t.eligible());
    }

    @Test
    public void seventyNineIsNotEnoughEightyIs() {
        ListeningTracker t = new ListeningTracker();
        play(t, 0, 79_000, 1);
        assertFalse(t.eligible());
        t.progress(90_000, DURATION); // 탐색으로 건너뜀 (안 셈)
        play(t, 90_000, 91_000, 1);
        assertEquals(80_000, t.coveredMs());
        assertTrue(t.eligible());
    }

    @Test
    public void fasterPlaybackStillCounts() {
        ListeningTracker t = new ListeningTracker();
        play(t, 0, DURATION, 1.5);
        assertTrue(t.eligible());
        assertEquals(1, t.segments().size());
    }

    @Test
    public void generationChangesOnlyWhenNewAudioIsHeard() {
        ListeningTracker t = new ListeningTracker();
        play(t, 0, 5_000, 1);
        int g = t.generation();
        t.progress(5_000, DURATION); // 멈춘 상태의 같은 위치
        assertEquals(g, t.generation());
    }
}
