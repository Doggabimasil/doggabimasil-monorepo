package kr.doggabi.masil.chat;

import org.junit.Test;
import static org.junit.Assert.*;
import java.util.List;

public class ConversationLogTest {
    private QuestionRequest request(String id, String text) {
        return new QuestionRequest("JEONGNEUNG", "story", "session", "context", id, text, null);
    }
    @Test public void newQuestionRetainsEarlierAnswerAndSources() {
        ConversationLog log = new ConversationLog();
        log.start(request("one", "첫 질문"), false);
        AnswerSource source = new AnswerSource("제목", "기관", "https://example.org/doc", "근거");
        log.complete(new QuestionResult("one", "server-one", AnswerStatus.ANSWERED, "답변", List.of(source), "receipt", true, null, false));
        log.start(request("two", "다음 질문"), false);
        assertEquals(1, log.previous().size());
        assertEquals("첫 질문", log.previous().get(0).question);
        assertSame(source, log.previous().get(0).result.sources.get(0));
    }
    @Test public void retryUpdatesSameTurnAndLateResultCannotReplaceIt() {
        ConversationLog log = new ConversationLog();
        log.start(request("one", "질문"), false);
        log.complete(QuestionResult.of("one", AnswerStatus.TIMED_OUT, null));
        log.start(request("retry", "질문"), true);
        log.complete(QuestionResult.of("one", AnswerStatus.ANSWERED, "늦은 답"));
        log.complete(QuestionResult.of("retry", AnswerStatus.FAILED, null));
        log.start(request("two", "새 질문"), false);
        assertEquals(1, log.previous().size());
        assertEquals(AnswerStatus.FAILED, log.previous().get(0).result.status);
    }
    @Test public void cancellationRemainsVisibleAndClearDiscardsSession() {
        ConversationLog log = new ConversationLog();
        log.start(request("one", "취소할 질문"), false);
        log.complete(QuestionResult.of("one", AnswerStatus.CANCELLED, null));
        log.start(request("two", "새 질문"), false);
        List<ConversationLog.Turn> snapshot = log.previous();
        assertEquals(AnswerStatus.CANCELLED, snapshot.get(0).result.status);
        log.clear();
        assertTrue(log.previous().isEmpty());
        assertEquals(1, snapshot.size());
    }

    @Test public void idleExpiryDiscardsHistoryAtThirtyMinutesAndDoesNotExpirePendingRequest() {
        long[] now = {0}; ConversationLog log = new ConversationLog(() -> now[0]);
        log.start(request("one", "질문"), false);
        now[0] = ConversationLog.IDLE_LIMIT_MS;
        assertFalse(log.expireIfIdle());
        log.complete(QuestionResult.of("one", AnswerStatus.ANSWERED, "답변"));
        now[0] += ConversationLog.IDLE_LIMIT_MS - 1;
        assertFalse(log.expireIfIdle());
        now[0]++;
        assertTrue(log.expireIfIdle());
        assertTrue(log.previous().isEmpty());
    }
}
