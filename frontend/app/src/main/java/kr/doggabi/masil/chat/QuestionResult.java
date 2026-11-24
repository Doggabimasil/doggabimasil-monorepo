package kr.doggabi.masil.chat;

import java.util.Collections;
import java.util.List;

public final class QuestionResult {
    /** 앱이 만든 작업 ID. 화면의 현재 작업과 맞는지 확인한다. */
    public final String clientRequestId;
    /** 서버 작업 ID. 작업 생성 전 거절·통신 실패면 null. */
    public final String requestId;
    /** 서버가 발급한 답변 ID. 신고 대상이며 질문 작업 ID와 다르다. */
    public final String answerId;
    public final AnswerStatus status;
    /** 정상·부분 답변 본문 또는 근거 부족·거절·명확화 안내 문구. */
    public final String text;
    public final List<AnswerSource> sources;
    /** 글자·출처 표시 후 receipt에 쓰는 값. 수신 확인할 결과가 없으면 null. */
    public final String deliveryId;
    /** 서버가 음성 후보로 표시한 답변. 실제 재생 전 현장·전면·이야기 조건을 다시 확인한다. */
    public final boolean voiceEligible;
    /** 서버 오류 코드. 없으면 null. */
    public final String errorCode;
    /** 서버가 이 실패를 재시도 가능으로 표시했는지. */
    public final boolean retryable;
    /** 추천 질문의 검수 답변이면 미리 만든 음성 자산 경로. 서버 답변이면 null. */
    public final String suggestedAudioAsset;
    /** 서버가 실제로 답한 언어(ko·en·zh-CN). 모르면 null이며 한국어로 다룬다. 답변 음성의 언어를 정한다. */
    public final String language;

    public QuestionResult(String clientRequestId, String requestId, AnswerStatus status, String text,
                          List<AnswerSource> sources, String deliveryId, boolean voiceEligible,
                          String errorCode, boolean retryable) {
        this(clientRequestId, requestId, null, status, text, sources, deliveryId,
                voiceEligible, errorCode, retryable);
    }

    public QuestionResult(String clientRequestId, String requestId, String answerId,
                          AnswerStatus status, String text, List<AnswerSource> sources,
                          String deliveryId, boolean voiceEligible, String errorCode, boolean retryable) {
        this(clientRequestId, requestId, answerId, status, text, sources, deliveryId, voiceEligible, errorCode,
                retryable, null, null);
    }

    private QuestionResult(String clientRequestId, String requestId, String answerId,
                           AnswerStatus status, String text, List<AnswerSource> sources, String deliveryId,
                           boolean voiceEligible, String errorCode, boolean retryable, String suggestedAudioAsset,
                           String language) {
        this.suggestedAudioAsset = suggestedAudioAsset;
        this.language = language;
        this.answerId = answerId;
        this.clientRequestId = clientRequestId;
        this.requestId = requestId;
        this.status = status;
        this.text = text;
        this.sources = sources == null ? Collections.emptyList() : sources;
        this.deliveryId = deliveryId;
        this.voiceEligible = voiceEligible;
        this.errorCode = errorCode;
        this.retryable = retryable;
    }

    /** 서버 응답 없이 앱에서 정한 결과(시간 초과·통신 실패 등). */
    public static QuestionResult of(String clientRequestId, AnswerStatus status, String text) {
        return new QuestionResult(clientRequestId, null, status, text, null, null,
                false, null, status.isRetryable());
    }

    /** 추천 질문 칩의 검수 답변. 서버 작업·수신 확인·신고·질문 횟수와 무관하다. */
    public static QuestionResult suggested(String clientRequestId, String text, List<AnswerSource> sources,
                                           String audioAsset) {
        return new QuestionResult(clientRequestId, null, null, AnswerStatus.ANSWERED, text, sources, null,
                true, null, false, audioAsset, null);
    }

    /** 같은 결과에 서버가 알려 준 답변 언어를 붙인다. */
    public QuestionResult inLanguage(String language) {
        return new QuestionResult(clientRequestId, requestId, answerId, status, text, sources, deliveryId,
                voiceEligible, errorCode, retryable, suggestedAudioAsset, language);
    }

    public boolean isSuggested() {
        return suggestedAudioAsset != null;
    }

    /** 수신 확인(receipt)을 보내야 하는 결과인지. */
    public boolean needsReceipt() {
        return requestId != null && deliveryId != null;
    }
}
