package kr.doggabi.masil.narration;

import java.util.ArrayList;
import java.util.List;

/**
 * 해설 대본의 문장별 시작 시각으로, 지금 재생 위치에서 읽고 있는 문장을 알려 준다(가사 화면처럼).
 *
 * 시각은 미리 만든 &lt;음원&gt;.sentences.json(fromStarts)을 먼저 쓴다. 그 파일이 없을 때만 아래 추정(build)을 쓴다:
 * 음원의 말소리 구간(쉬는 틈으로 나눈 구간)만으로 맞춘다. 문장마다 연속한 구간 묶음을 하나씩 주되,
 * 묶음 길이가 그 문장의 글자 수 비율과 가깝고 문장 사이에는 긴 쉼이 오도록 하는 배치를 동적 계획법으로 고른다.
 * 한국어·영어·중국어 모두 같은 방식으로 맞춘다. 구간이 문장보다 적으면 글자 수 비율로만 나눈다.
 */
public final class TranscriptSync {
    private static final String ENDS = ".?!。？！…";
    private static final String CLOSERS = "\"'”’」』)）]";
    private static final double LENGTH_WEIGHT = 4.0;
    private static final double GAP_WEIGHT = 1.0;

    /** 문장의 글자 위치 [시작, 끝). */
    public final int[][] ranges;
    /** 문장이 시작하는 재생 위치(ms). */
    public final long[] starts;

    private TranscriptSync(int[][] ranges, long[] starts) {
        this.ranges = ranges;
        this.starts = starts;
    }

    /** 맞출 수 없으면(문장·구간이 없으면) null. */
    public static TranscriptSync build(String text, long[][] speech) {
        if (text == null || speech == null || speech.length == 0) return null;
        List<int[]> sentences = sentences(text);
        int n = sentences.size(), m = speech.length;
        if (n == 0) return null;
        int[][] ranges = sentences.toArray(new int[0][]);
        double[] weight = new double[n];
        double total = 0;
        for (int i = 0; i < n; i++) {
            weight[i] = Math.max(1, visible(text, ranges[i][0], ranges[i][1]));
            total += weight[i];
        }
        long first = speech[0][0], span = Math.max(1, speech[m - 1][1] - first);
        long[] starts = new long[n];
        if (m < n) {
            double t = first;
            for (int i = 0; i < n; i++) {
                starts[i] = Math.round(t);
                t += span * weight[i] / total;
            }
            return new TranscriptSync(ranges, starts);
        }
        double[] expected = new double[n];
        for (int i = 0; i < n; i++) expected[i] = span * weight[i] / total;
        double[][] cost = new double[n + 1][m + 1];
        int[][] back = new int[n + 1][m + 1];
        for (double[] row : cost) java.util.Arrays.fill(row, Double.POSITIVE_INFINITY);
        cost[0][0] = 0;
        for (int i = 1; i <= n; i++) {
            for (int b = i; b <= m - (n - i); b++) {
                double best = Double.POSITIVE_INFINITY;
                int arg = i - 1;
                for (int a = i - 1; a < b; a++) {
                    if (cost[i - 1][a] == Double.POSITIVE_INFINITY) continue;
                    double length = speech[b - 1][1] - speech[a][0];
                    double miss = (length - expected[i - 1]) / Math.max(expected[i - 1], 1500);
                    double c = LENGTH_WEIGHT * miss * miss;
                    if (b < m) c -= GAP_WEIGHT * Math.min(speech[b][0] - speech[b - 1][1], 1500) / 1000.0;
                    double value = cost[i - 1][a] + c;
                    if (value < best) {
                        best = value;
                        arg = a;
                    }
                }
                cost[i][b] = best;
                back[i][b] = arg;
            }
        }
        int b = m;
        for (int i = n; i >= 1; i--) {
            int a = back[i][b];
            starts[i - 1] = speech[a][0];
            b = a;
        }
        return new TranscriptSync(ranges, starts);
    }

    /**
     * 미리 만든 문장 시작 시각(build_sentence_sync.py가 음성 인식 단어 시각으로 만든 &lt;음원&gt;.sentences.json)으로 맞춘다.
     * 대본의 문장 수와 다르면(대본이 바뀌었으면) null.
     */
    public static TranscriptSync fromStarts(String text, long[] startsMs) {
        if (text == null || startsMs == null) return null;
        List<int[]> sentences = sentences(text);
        if (sentences.isEmpty() || sentences.size() != startsMs.length) return null;
        return new TranscriptSync(sentences.toArray(new int[0][]), startsMs.clone());
    }

    /** 재생 위치에서 읽고 있는 문장 번호. 첫 문장 전이면 0. */
    public int indexAt(long positionMs) {
        int index = 0;
        // 문장이 시작하기 조금 전부터 밝혀 눈이 먼저 따라가게 한다.
        while (index + 1 < starts.length && starts[index + 1] <= positionMs + 200) index++;
        return index;
    }

    /** 문단(빈 줄)으로 나누고, 문장 끝 부호(뒤따르는 닫는 따옴표 포함)에서 문장을 나눈다. */
    static List<int[]> sentences(String text) {
        List<int[]> out = new ArrayList<>();
        int length = text.length(), start = 0;
        for (int i = 0; i < length; i++) {
            char ch = text.charAt(i);
            if (ch == '\n') {
                add(out, text, start, i);
                start = i + 1;
                continue;
            }
            if (ENDS.indexOf(ch) < 0) continue;
            int j = i + 1;
            while (j < length && (ENDS.indexOf(text.charAt(j)) >= 0 || CLOSERS.indexOf(text.charAt(j)) >= 0)) j++;
            boolean wide = ch == '。' || ch == '？' || ch == '！';
            if (j >= length || Character.isWhitespace(text.charAt(j)) || wide) {
                add(out, text, start, j);
                start = j;
                i = j - 1;
            }
        }
        add(out, text, start, length);
        return out;
    }

    private static void add(List<int[]> out, String text, int start, int end) {
        while (start < end && Character.isWhitespace(text.charAt(start))) start++;
        while (end > start && Character.isWhitespace(text.charAt(end - 1))) end--;
        if (end > start) out.add(new int[]{start, end});
    }

    private static int visible(String text, int start, int end) {
        int count = 0;
        for (int i = start; i < end; i++) if (!Character.isWhitespace(text.charAt(i))) count++;
        return count;
    }
}
