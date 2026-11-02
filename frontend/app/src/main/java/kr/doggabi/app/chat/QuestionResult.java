package kr.doggabi.app.chat;

import java.util.Collections;
import java.util.List;

public final class QuestionResult {
    public final String requestId;
    public final AnswerStatus status;
    /** 정상·부분 답변 본문 또는 보류·거절·명확화·오류 안내 문구. */
    public final String text;
    public final List<AnswerSource> sources;
    /** 서버가 답변 음성을 준비한 경우의 주소. 없으면 null. */
    public final String audioUrl;

    public QuestionResult(String requestId, AnswerStatus status, String text,
                          List<AnswerSource> sources, String audioUrl) {
        this.requestId = requestId;
        this.status = status;
        this.text = text;
        this.sources = sources == null ? Collections.emptyList() : sources;
        this.audioUrl = audioUrl;
    }

    public static QuestionResult of(String requestId, AnswerStatus status, String text) {
        return new QuestionResult(requestId, status, text, null, null);
    }
}
