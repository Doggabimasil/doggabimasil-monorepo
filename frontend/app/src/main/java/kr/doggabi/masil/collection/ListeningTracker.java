package kr.doggabi.masil.collection;

import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 고유 청취율 측정 (D11 · COLL01): 실제로 재생된 서로 다른 음원 구간만 모은다.
 * <ul>
 *   <li>해설 플레이어의 진행 신호(250ms마다)가 조금씩 앞으로 갈 때만 "들은 구간"으로 센다</li>
 *   <li>건너뛰기(15초)·탐색처럼 크게 뛴 구간, 뒤로 감기는 세지 않는다</li>
 *   <li>같은 구간을 다시 들어도 한 번만 센다 (구간 합집합)</li>
 * </ul>
 * 미저장 청취 기록은 <b>지금 해설 세션 · 지금 회원 · 지금 이야기</b> 하나에만 묶인다.
 * <ul>
 *   <li>해설 세션 = 해설 화면의 ViewModel. 화면 회전 · 일시정지 · 질문으로는 바뀌지 않아 기록이 유지된다</li>
 *   <li>세션이 끝나거나(화면 종료) · 회원이 바뀌거나(로그아웃 · 다른 회원 · 로그인) · 이야기가 바뀌면
 *       이전 기록을 이어받지 않고 새로 센다</li>
 * </ul>
 * 앱 메모리에만 두고 서버에는 저장할 때만 보낸다. 서버가 같은 계산으로 다시 검산한다.
 */
public final class ListeningTracker {

    /** 1.5배속(250ms → 375ms)과 진행 신호 지연까지 허용하고, 15초 건너뛰기는 제외하는 간격. */
    static final long MAX_NATURAL_STEP_MS = 1_500;

    private static ListeningTracker active;
    private static long nextToken = 1;

    /**
     * 해설 플레이어 진행 신호 (NarrationViewModel.onProgress → CollectionHooks).
     *
     * @param session   해설 세션 (NarrationViewModel). 다른 세션이면 새로 센다
     * @param memberUid 등록 회원 UID. 비회원 · 익명이면 null
     */
    static synchronized void onProgress(Object session, @Nullable String memberUid, String storyId,
                                        long positionMs, long durationMs) {
        if (session == null || storyId == null) return;
        if (active == null || !active.belongsTo(session, memberUid, storyId)) {
            active = new ListeningTracker(session, memberUid, storyId);
        }
        active.progress(positionMs, durationMs);
    }

    static synchronized void onBundleProgress(Object session, @Nullable String memberUid, String storyId,
                                              ListeningBundle bundle, String trackId, long positionMs, long durationMs) {
        if (session == null || bundle == null || !bundle.storyId.equals(storyId)) return;
        if (active == null || !active.belongsTo(session, memberUid, storyId)) {
            active = new ListeningTracker(session, memberUid, storyId);
        }
        active.bundleProgress(bundle, trackId, positionMs, durationMs);
    }

    /** 지금 회원 · 이야기의 미저장 청취 기록. 다른 회원 · 다른 이야기 · 끝난 세션이면 null (0%로 본다). */
    @Nullable
    static synchronized ListeningTracker current(@Nullable String memberUid, String storyId) {
        if (active == null || active.session.get() == null) return null;
        if (!Objects.equals(active.uid, memberUid) || !active.storyId.equals(storyId)) return null;
        return active;
    }

    /** 저장 요청을 보낸 뒤 장소 · 세션 · 회원이 바뀌었는지 (늦게 온 응답을 무시할 때). */
    static synchronized boolean isCurrent(long token) {
        return active != null && active.token == token && active.session.get() != null;
    }

    /** 「버리기」. 해당 기록만 지운다. */
    static synchronized void discard(long token) {
        if (active != null && active.token == token) active = null;
    }

    /** 해설 세션 종료 (NarrationViewModel.onCleared). */
    static synchronized void endSession(Object session) {
        if (active != null && active.session.get() == session) active = null;
    }

    /** 회원이 바뀌면 이전 회원의 기록은 모두 버린다. */
    static synchronized void resetAll() {
        active = null;
    }

    final long token;
    private final WeakReference<Object> session;
    @Nullable private final String uid;
    private final String storyId;

    private final List<long[]> merged = new ArrayList<>();
    private long durationMs;
    private long last = -1;
    private String lastTrackId, bundleVersion;
    private int generation;
    private boolean saved;

    /** 단위 테스트용: 세션 · 회원 없이 구간 계산만 확인한다. */
    ListeningTracker() {
        this(new Object(), null, "test");
    }

    private ListeningTracker(Object session, @Nullable String uid, String storyId) {
        synchronized (ListeningTracker.class) {
            this.token = nextToken++;
        }
        this.session = new WeakReference<>(session);
        this.uid = uid;
        this.storyId = storyId;
    }

    private boolean belongsTo(Object session, @Nullable String uid, String storyId) {
        return this.session.get() == session && Objects.equals(this.uid, uid) && this.storyId.equals(storyId);
    }

    synchronized void progress(long positionMs, long durationMs) {
        if (durationMs <= 0 || positionMs < 0) return;
        this.durationMs = durationMs;
        long p = Math.min(positionMs, durationMs);
        if (last >= 0 && p > last && p - last <= MAX_NATURAL_STEP_MS) {
            add(last, p);
            generation++;
        }
        last = p;
    }

    synchronized void bundleProgress(ListeningBundle bundle, String trackId, long positionMs, long actualDurationMs) {
        ListeningBundle.Track track = bundle.track(trackId);
        if (track == null || actualDurationMs <= 0 || positionMs < 0
                || Math.abs(actualDurationMs - track.durationMs) > 100) return;
        if (!bundle.version.equals(bundleVersion)) {
            merged.clear(); last = -1; lastTrackId = null; generation = 0; saved = false;
            bundleVersion = bundle.version;
        }
        // 인접한 음원의 경계를 넘는 이동도 재생한 것으로 계산하지 않는다.
        if (!trackId.equals(lastTrackId)) last = -1;
        lastTrackId = trackId;
        progress(track.offsetMs + Math.min(positionMs, track.durationMs), bundle.totalDurationMs);
    }

    private void add(long start, long end) {
        int i = 0;
        while (i < merged.size() && merged.get(i)[1] < start) i++;
        long s = start;
        long e = end;
        while (i < merged.size() && merged.get(i)[0] <= e) {
            s = Math.min(s, merged.get(i)[0]);
            e = Math.max(e, merged.get(i)[1]);
            merged.remove(i);
        }
        merged.add(i, new long[] {s, e});
    }

    public synchronized long coveredMs() {
        long sum = 0;
        for (long[] seg : merged) sum += seg[1] - seg[0];
        return sum;
    }

    public synchronized long durationMs() {
        return durationMs;
    }

    /** 79%는 저장 불가, 80%부터 저장 가능. 서버와 같은 정수 비교. */
    public synchronized boolean eligible() {
        return durationMs > 0 && coveredMs() * 5 >= durationMs * 4;
    }

    public synchronized int percent() {
        return durationMs <= 0 ? 0 : (int) Math.min(100, coveredMs() * 100 / durationMs);
    }

    /** 서버로 보낼 [시작ms, 끝ms] 목록 (이미 합쳐진 상태, 복사본). */
    public synchronized List<long[]> segments() {
        List<long[]> copy = new ArrayList<>(merged.size());
        for (long[] seg : merged) copy.add(new long[] {seg[0], seg[1]});
        return copy;
    }

    /** 새로 들은 구간이 생길 때마다 바뀐다. 같은 청취에 대해 담기 제안을 두 번 띄우지 않는 데 쓴다. */
    synchronized int generation() {
        return generation;
    }

    /** 이 기록으로 도감 저장이 끝났는지. 끝났으면 장소 변경 · 종료 때 다시 묻지 않는다. */
    synchronized boolean saved() {
        return saved;
    }

    synchronized void markSaved() {
        saved = true;
    }

    String storyId() {
        return storyId;
    }
}
