package kr.doggabi.masil.core;

import okhttp3.OkHttpClient;

/**
 * 앱 전체가 같이 쓰는 OkHttp 클라이언트.
 *
 * 화면·기능마다 new OkHttpClient()를 만들면 연결 풀과 작업 스레드가 그만큼 따로 생긴다. 기능별 설정(시간 제한·재시도)은
 * client().newBuilder()로 덧붙이면 연결 풀과 스레드는 그대로 같이 쓴다.
 */
public final class Http {
    private static final OkHttpClient CLIENT = new OkHttpClient.Builder()
            .retryOnConnectionFailure(false)
            .followRedirects(false)
            .build();

    private Http() {
    }

    public static OkHttpClient client() {
        return CLIENT;
    }
}
