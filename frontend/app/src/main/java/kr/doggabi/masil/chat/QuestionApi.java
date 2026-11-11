package kr.doggabi.masil.chat;

/** 민섭 질문 API(v0.1.0) 연결 지점. HttpQuestionApi가 실제 서버를 사용하며 설정 누락은 UnavailableQuestionApi로 표시한다. */
public interface QuestionApi {

    interface Callback {
        /** 메인 스레드에서 호출한다. 처리 중(PROCESSING)이 끝난 결과만 전달한다. */
        void onResult(QuestionResult result);
    }

    interface Call {
        /** 앱의 대기만 끝낸다(시간 초과·화면 종료). 서버 작업은 취소하지 않는다. */
        void stop();

        /** 사용자의 명시적 취소. 대기를 끝내고 서버에 cancel을 보낸다. */
        void cancel();

        /** 서버가 작업을 접수했으면 그 requestId, 아직 모르면 null. 시간 초과 뒤 재시도 연결에 쓴다. */
        String requestId();
    }

    interface ReportCallback {
        /** 접수 성공 또는 이미 신고됨(409). 메인 스레드에서 호출한다. */
        void onReported();
        /** 네트워크 오류·서버 오류. retryable이면 같은 clientReportId로 재전송할 수 있다. */
        void onReportFailed(boolean retryable);
    }

    Call ask(QuestionRequest request, Callback callback);

    /** 글자·출처를 표시할 수 있게 된 뒤 보낸다. 같은 deliveryId 재전송은 서버가 중복 차감하지 않는다. */
    void acknowledge(QuestionResult result);

    /** 이야기·계정 전환이나 화면 종료 때 세션 원문을 폐기하도록 알린다. 반복해도 된다. */
    void closeSession(String sessionId);

    /** reason: "wrong_fact"|"no_source"|"inappropriate"|"etc". 같은 clientReportId 재전송은 서버가 중복 처리한다. */
    void report(String answerId, String reason, String clientReportId, ReportCallback callback);
}
