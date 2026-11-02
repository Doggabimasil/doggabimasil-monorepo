package kr.doggabi.app.chat;

/** 민섭 RAG API 연결 지점. 실제 구현이 나오면 MockQuestionApi를 교체한다. */
public interface QuestionApi {

    interface Callback {
        /** 메인 스레드에서 호출한다. */
        void onResult(QuestionResult result);
    }

    interface Call {
        void cancel();
    }

    Call ask(QuestionRequest request, Callback callback);
}
