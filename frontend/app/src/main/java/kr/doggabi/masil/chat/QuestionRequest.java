package kr.doggabi.masil.chat;

/** 질문 API에 보내는 한 작업. 위치는 전송 순간에 따로 붙이고 여기에는 담지 않는다. */
public final class QuestionRequest {
    public final String siteId;
    public final String storyId;
    /** 현재 이야기의 대화 세션. 이야기·계정 전환 때 닫는다. */
    public final String sessionId;
    /** 현재 이야기 화면의 문맥. 다른 문맥의 늦은 결과를 걸러낸다. */
    public final String contextId;
    /** 같은 작업을 다시 확인할 때 유지해 서버가 중복 생성·차감하지 않게 한다. */
    public final String clientRequestId;
    public final String question;
    /** 수동 재시도일 때 최초 실패 작업의 서버 requestId. 새 질문은 null. */
    public final String retryOfRequestId;

    public QuestionRequest(String siteId, String storyId, String sessionId, String contextId,
                           String clientRequestId, String question, String retryOfRequestId) {
        this.siteId = siteId;
        this.storyId = storyId;
        this.sessionId = sessionId;
        this.contextId = contextId;
        this.clientRequestId = clientRequestId;
        this.question = question;
        this.retryOfRequestId = retryOfRequestId;
    }
}
