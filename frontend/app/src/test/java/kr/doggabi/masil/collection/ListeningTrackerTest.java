package kr.doggabi.masil.collection;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import org.junit.After;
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

    /** 최대 배속(2배)으로 들어도 250ms마다 약 500ms씩 나아가므로 건너뛰기로 보지 않고 전부 센다. */
    @Test
    public void maximumSpeedCountsEverything() {
        ListeningTracker t = new ListeningTracker();
        play(t, 0, DURATION, 2);
        assertEquals(DURATION, t.coveredMs());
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

    // --- 미저장 기록은 지금 세션 · 회원 · 이야기에만 묶인다 (민섭 1번) ---

    private static final String JN = "JEONGNEUNG-01";

    @After
    public void clear() {
        ListeningTracker.resetAll();
    }

    /** 세션(ViewModel)을 통해 250ms 진행 신호를 보낸다. */
    private static void listen(Object session, String uid, String story, long from, long to) {
        for (long p = from; p <= to; p += 250) ListeningTracker.onProgress(session, uid, story, p, DURATION);
    }

    @Test
    public void rotationPauseAndQuestionsKeepTheSameSessionRecord() {
        Object viewModel = new Object();   // 화면을 다시 만들어도 같은 ViewModel
        listen(viewModel, "u1", JN, 0, 50_000);
        ListeningTracker first = ListeningTracker.current("u1", JN);
        // 일시정지 · 질문: 진행 신호가 같은 위치로 멈췄다가 이어진다
        ListeningTracker.onProgress(viewModel, "u1", JN, 50_000, DURATION);
        listen(viewModel, "u1", JN, 50_000, 80_000);
        assertSame(first, ListeningTracker.current("u1", JN));
        assertTrue(ListeningTracker.current("u1", JN).eligible());
    }

    @Test
    public void newSessionAccountOrStoryStartsOver() {
        Object viewModel = new Object();
        listen(viewModel, "u1", JN, 0, 90_000);
        long token = ListeningTracker.current("u1", JN).token;

        // 다른 회원에게는 보이지 않는다 (로그아웃 → null, 다른 회원 → u2)
        assertNull(ListeningTracker.current(null, JN));
        assertNull(ListeningTracker.current("u2", JN));

        // 해설 화면을 닫음(세션 종료) → 이어받지 않는다
        ListeningTracker.endSession(viewModel);
        assertNull(ListeningTracker.current("u1", JN));
        assertFalse(ListeningTracker.isCurrent(token));

        // 새 세션은 0부터
        Object next = new Object();
        listen(next, "u1", JN, 0, 10_000);
        assertEquals(10, ListeningTracker.current("u1", JN).percent());

        // 다른 이야기로 바뀌면 이전 이야기 기록은 사라진다
        listen(next, "u1", "UIREUNG-01", 0, 1_000);
        assertNull(ListeningTracker.current("u1", JN));
        assertNotNull(ListeningTracker.current("u1", "UIREUNG-01"));
    }

    @Test
    public void accountChangeMidSessionDoesNotCarryEligibility() {
        Object viewModel = new Object();
        listen(viewModel, null, JN, 0, 90_000);            // 비회원으로 90%
        ListeningTracker guest = ListeningTracker.current(null, JN);
        assertTrue(guest.eligible());
        listen(viewModel, "u1", JN, 90_000, 91_000);       // 로그인 후 같은 화면에서 이어 들음
        ListeningTracker member = ListeningTracker.current("u1", JN);
        assertNotSame(guest, member);
        assertFalse(member.eligible());
        assertFalse(ListeningTracker.isCurrent(guest.token)); // 이전 저장 응답은 무시 대상
    }

    @Test
    public void discardOnlyDropsThatRecordAndSavedIsRemembered() {
        Object viewModel = new Object();
        listen(viewModel, "u1", JN, 0, 85_000);
        ListeningTracker t = ListeningTracker.current("u1", JN);
        t.markSaved();
        assertTrue(ListeningTracker.current("u1", JN).saved());
        ListeningTracker.discard(t.token + 1);              // 다른 기록 번호 → 그대로
        assertNotNull(ListeningTracker.current("u1", JN));
        ListeningTracker.discard(t.token);
        assertNull(ListeningTracker.current("u1", JN));
    }
    @org.junit.Test public void confirmedDiscardEndsSameViewModelScopeBeforePlaybackReload() {
        Object vm = new Object();
        for (int p = 0; p <= 8000; p += 1000) ListeningTracker.onProgress(vm, "member", "story", p, 10000);
        org.junit.Assert.assertTrue(ListeningTracker.current("member", "story").eligible());
        ListeningTracker.endSession(vm);
        ListeningTracker.onProgress(vm, "member", "story", 0, 10000);
        org.junit.Assert.assertEquals(0, ListeningTracker.current("member", "story").coveredMs());
        org.junit.Assert.assertFalse(ListeningTracker.current("member", "story").eligible());
    }

}
