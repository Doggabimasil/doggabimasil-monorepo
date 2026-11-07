package kr.doggabi.server.collection;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 고유 청취율 = 실제로 들은 서로 다른 음원 구간의 합 ÷ 전체 길이 (D11 · 도감 명세 9장 "구간 합집합 기준").
 * 같은 구간을 여러 번 들어도 한 번만 센다. 건너뛴 구간은 앱이 구간으로 보내지 않는다.
 */
final class ListeningCoverage {

	/** 79%는 저장 불가, 80%부터 저장 가능 (PRD 인수 기준 "청취 자격"). 정수로 비교해 소수 오차를 없앤다. */
	static boolean eligible(long coveredMs, long durationMs) {
		return coveredMs * 5 >= durationMs * 4;
	}

	static final long MIN_DURATION_MS = 1_000;
	static final long MAX_DURATION_MS = 3 * 60 * 60 * 1_000L;
	static final int MAX_SEGMENTS = 2_000;

	private ListeningCoverage() {
	}

	/**
	 * @param durationMs 음원 전체 길이
	 * @param segments   [시작ms, 끝ms] 목록. 순서·겹침은 상관없다
	 * @return 실제로 들은 서로 다른 구간의 합(ms)
	 * @throws IllegalArgumentException 길이·구간 형식이 맞지 않을 때
	 */
	static long coveredMs(Long durationMs, List<List<Long>> segments) {
		if (durationMs == null || durationMs < MIN_DURATION_MS || durationMs > MAX_DURATION_MS) {
			throw new IllegalArgumentException("durationMs");
		}
		if (segments == null || segments.size() > MAX_SEGMENTS) {
			throw new IllegalArgumentException("segments");
		}
		List<long[]> list = new ArrayList<>(segments.size());
		for (List<Long> s : segments) {
			if (s == null || s.size() != 2 || s.get(0) == null || s.get(1) == null) {
				throw new IllegalArgumentException("segment");
			}
			long start = s.get(0);
			long end = s.get(1);
			if (start < 0 || end > durationMs || start >= end) {
				throw new IllegalArgumentException("segment");
			}
			list.add(new long[] {start, end});
		}
		list.sort(Comparator.comparingLong(a -> a[0]));
		long covered = 0;
		long curStart = -1;
		long curEnd = -1;
		for (long[] s : list) {
			if (s[0] > curEnd) {
				if (curEnd > curStart) covered += curEnd - curStart;
				curStart = s[0];
				curEnd = s[1];
			} else if (s[1] > curEnd) {
				curEnd = s[1];
			}
		}
		if (curEnd > curStart) covered += curEnd - curStart;
		return covered;
	}
}
