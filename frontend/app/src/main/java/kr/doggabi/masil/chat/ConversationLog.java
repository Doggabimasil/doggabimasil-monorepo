package kr.doggabi.masil.chat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Screen history for the current in-memory session. Never sent to the RAG worker as context. */
public final class ConversationLog {
    public static final class Turn {
        public final String question;
        public final String clientRequestId;
        public final QuestionResult result;
        Turn(String question, String id, QuestionResult result) {
            this.question = question; this.clientRequestId = id; this.result = result;
        }
    }
    public static final long IDLE_LIMIT_MS = 30 * 60_000L;
    private final java.util.function.LongSupplier clock;
    private long lastUsed;
    public ConversationLog() { this(() -> System.nanoTime() / 1_000_000L); }
    public ConversationLog(java.util.function.LongSupplier clock) { this.clock = clock; }
    private final List<Turn> turns = new ArrayList<>();
    public boolean expireIfIdle() {
        if (turns.isEmpty() || turns.get(turns.size() - 1).result == null) return false;
        if (clock.getAsLong() - lastUsed < IDLE_LIMIT_MS) return false;
        clear(); return true;
    }

    /** A retry updates the same visible question; a new submission appends a turn. */
    public void start(QuestionRequest request, boolean retry) {
        lastUsed = clock.getAsLong();
        Turn turn = new Turn(request.question, request.clientRequestId, null);
        if (retry && !turns.isEmpty()) turns.set(turns.size() - 1, turn);
        else turns.add(turn);
    }
    /** A suggested chip answer is already complete when it is added. */
    public void addCompleted(String question, QuestionResult result) {
        lastUsed = clock.getAsLong();
        turns.add(new Turn(question, result.clientRequestId, result));
    }
    public void complete(QuestionResult result) {
        if (turns.isEmpty()) return;
        int last = turns.size() - 1;
        Turn turn = turns.get(last);
        if (turn.clientRequestId.equals(result.clientRequestId)) {
            lastUsed = clock.getAsLong();
            turns.set(last, new Turn(turn.question, turn.clientRequestId, result));
        }
    }
    public List<Turn> previous() {
        return Collections.unmodifiableList(new ArrayList<>(turns.subList(0, Math.max(0, turns.size() - 1))));
    }
    public void clear() { turns.clear(); }
}
