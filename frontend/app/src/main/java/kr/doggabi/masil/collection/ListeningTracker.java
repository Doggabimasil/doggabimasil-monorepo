package kr.doggabi.masil.collection;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 고유 청취율 측정 (D11 · COLL01): 실제로 재생된 서로 다른 음원 구간만 모은다.
 * <ul>
 *   <li>해설 플레이어의 진행 신호(250ms마다)가 조금씩 앞으로 갈 때만 "들은 구간"으로 센다</li>
 *   <li>건너뛰기(⟩ 15초)·탐색처럼 크게 뛴 구간, 뒤로 감기는 세지 않는다</li>
 *   <li>같은 구간을 다시 들어도 한 번만 센다 (구간 합집합)</li>
 * </ul>
 * 저장 초안처럼 앱 메모리에만 두고, 앱 프로세스가 끝나면 사라진다 (D03·D04). 서버가 같은 계산으로 다시 검산한다.
 */
public final class ListeningTracker {

    /** 1.5배속(250ms → 375ms)과 진행 신호 지연까지 허용하고, 15초 건너뛰기는 제외하는 간격. */
    static final long MAX_NATURAL_STEP_MS = 1_500;

    private static final Map<String, ListeningTracker> BY_STORY = new HashMap<>();

    public static synchronized ListeningTracker of(String storyId) {
        ListeningTracker tracker = BY_STORY.get(storyId);
        if (tracker == null) {
            tracker = new ListeningTracker();
            BY_STORY.put(storyId, tracker);
        }
        return tracker;
    }

    /** 해설 플레이어 진행 신호. NarrationViewModel.onProgress에서 부른다 (화면이 꺼져 있어도 재생 중이면 들어온다). */
    public static void onProgress(String storyId, long positionMs, long durationMs) {
        if (storyId == null) return;
        of(storyId).progress(positionMs, durationMs);
    }

    private final List<long[]> merged = new ArrayList<>();
    private long durationMs;
    private long last = -1;
    private int generation;

    ListeningTracker() {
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

    /** 서버로 보낼 [시작ms, 끝ms] 목록 (이미 합쳐진 상태). */
    public synchronized List<long[]> segments() {
        List<long[]> copy = new ArrayList<>(merged.size());
        for (long[] seg : merged) copy.add(new long[] {seg[0], seg[1]});
        return copy;
    }

    /** 새로 들은 구간이 생길 때마다 바뀐다. 같은 청취에 대해 담기 제안을 두 번 띄우지 않는 데 쓴다. */
    synchronized int generation() {
        return generation;
    }
}
