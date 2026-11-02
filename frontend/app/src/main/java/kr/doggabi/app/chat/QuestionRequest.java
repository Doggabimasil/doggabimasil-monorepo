package kr.doggabi.app.chat;

public final class QuestionRequest {
    public final String siteId;
    public final String storyId;
    public final String sessionId;
    /** 같은 질문을 재전송할 때 유지해 서버가 중복 차감하지 않게 한다. */
    public final String requestId;
    public final String question;

    public QuestionRequest(String siteId, String storyId, String sessionId,
                           String requestId, String question) {
        this.siteId = siteId;
        this.storyId = storyId;
        this.sessionId = sessionId;
        this.requestId = requestId;
        this.question = question;
    }
}
