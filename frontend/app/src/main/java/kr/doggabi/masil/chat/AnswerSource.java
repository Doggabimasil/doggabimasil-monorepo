package kr.doggabi.masil.chat;

/** 답변 출처: 제목·발행 기관·원문 링크·짧은 근거 설명. */
public final class AnswerSource {
    public final String title;
    public final String publisher;
    public final String url;
    public final String excerpt;

    public AnswerSource(String title, String publisher, String url, String excerpt) {
        this.title = title;
        this.publisher = publisher;
        this.url = url;
        this.excerpt = excerpt;
    }
}
