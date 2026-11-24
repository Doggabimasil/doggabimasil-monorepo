package kr.doggabi.masil.voice;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.concurrent.TimeUnit;

import kr.doggabi.masil.BuildConfig;
import okhttp3.Call;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * 서버 인물 목소리 API(POST /api/v1/voice/speech, backend VOICE_API.md) 클라이언트.
 * Firebase ID 토큰으로 호출하고 WAV 바이트를 받는다. 공급자 키는 서버에만 있다.
 * 자동 재시도·리다이렉트는 하지 않는다.
 */
public final class VoiceApi {

    /** 서버 오류 코드(예: VOICE_TIMEOUT)나 앱 쪽 실패 코드(NETWORK·INVALID_RESPONSE). */
    public static final class Failure extends IOException {
        public final String code;

        public Failure(String code) {
            super(code);
            this.code = code;
        }
    }

    private static final MediaType JSON = MediaType.get("application/json; charset=utf-8");
    /** 답변 3문장 정도의 24kHz 모노 WAV는 수백 KB다. 비정상적으로 큰 응답은 받지 않는다. */
    private static final long MAX_AUDIO_BYTES = 8_000_000;

    private final HttpUrl url;
    private final OkHttpClient client;
    private volatile Call activeCall;
    /** cancel()로 직접 취소한 요청. OkHttp는 시간 초과도 취소 상태로 만들기 때문에 따로 구분한다. */
    private volatile Call userCancelledCall;

    /** 빌드 설정의 VOICE_API_BASE_URL로 만든다. 비어 있거나 잘못되면 null(기기 목소리만 사용). */
    public static VoiceApi fromBuildConfig() {
        String base = BuildConfig.VOICE_API_BASE_URL;
        if (base.isEmpty()) return null;
        try {
            return new VoiceApi(base, BuildConfig.DEBUG);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** HTTPS 주소만 허용한다. 디버그 빌드는 adb reverse로 연결한 PC 서버(127.0.0.1·localhost) HTTP도 허용한다. */
    VoiceApi(String baseUrl, boolean allowLoopbackHttp) {
        HttpUrl base = HttpUrl.parse(baseUrl);
        boolean loopback = base != null && ("127.0.0.1".equals(base.host()) || "localhost".equals(base.host()));
        if (base == null || !(base.isHttps() || (allowLoopbackHttp && loopback))
                || !base.username().isEmpty() || !base.password().isEmpty()
                || !"/".equals(base.encodedPath()) || base.query() != null || base.fragment() != null) {
            throw new IllegalArgumentException("Voice API base URL must be HTTPS (or loopback HTTP in debug)");
        }
        this.url = base.resolve("/api/v1/voice/speech");
        this.client = new OkHttpClient.Builder().retryOnConnectionFailure(false).followRedirects(false).build();
    }

    // 로컬 HTTP 전송 테스트 전용
    VoiceApi(HttpUrl url, OkHttpClient client) {
        this.url = url;
        this.client = client;
    }

    /** 백그라운드 스레드에서 부른다. timeoutMs 안에 끝나지 않으면 Failure("TIMEOUT"). */
    public byte[] speech(String idToken, String siteId, String text, long timeoutMs) throws IOException {
        return speech(idToken, siteId, text, null, timeoutMs);
    }

    /** language는 답변 언어(en·zh-CN)이며 한국어는 null로 주고 요청에 넣지 않는다. */
    public byte[] speech(String idToken, String siteId, String text, String language, long timeoutMs) throws IOException {
        String body;
        try {
            JSONObject json = new JSONObject().put("siteId", siteId).put("text", text);
            if (language != null) json.put("language", language);
            body = json.toString();
        } catch (JSONException e) {
            throw new Failure("INVALID_REQUEST");
        }
        // 기다리는 시간은 남은 첫 음성 기한(timeoutMs) 하나로만 정한다. OkHttp 기본 연결·읽기·쓰기 제한(각 10초)이
        // 남아 있으면 서버가 합성하는 동안 10초 만에 끊겨 20초 기한보다 일찍 기기 TTS로 넘어간다.
        Call call = client.newBuilder()
                .connectTimeout(0, TimeUnit.MILLISECONDS)
                .readTimeout(0, TimeUnit.MILLISECONDS)
                .writeTimeout(0, TimeUnit.MILLISECONDS)
                .callTimeout(Math.max(1, timeoutMs), TimeUnit.MILLISECONDS).build()
                .newCall(new Request.Builder().url(url)
                        .header("Authorization", "Bearer " + idToken)
                        .header("Accept", "audio/wav, application/json")
                        .post(RequestBody.create(body, JSON))
                        .build());
        activeCall = call;
        try (Response response = call.execute()) {
            ResponseBody responseBody = response.body();
            if (!response.isSuccessful()) {
                throw new Failure(errorCode(responseBody, response.code()));
            }
            MediaType type = responseBody == null ? null : responseBody.contentType();
            if (type == null || !"audio".equals(type.type()) || responseBody.contentLength() > MAX_AUDIO_BYTES
                    || responseBody.source().request(MAX_AUDIO_BYTES + 1)) {
                throw new Failure("INVALID_RESPONSE");
            }
            byte[] wav = responseBody.bytes();
            if (wav.length < 44 || wav[0] != 'R' || wav[1] != 'I' || wav[2] != 'F' || wav[3] != 'F') {
                throw new Failure("INVALID_RESPONSE");
            }
            return wav;
        } catch (Failure e) {
            throw e;
        } catch (IOException e) {
            throw new Failure(userCancelledCall == call ? "CANCELLED"
                    : e instanceof java.io.InterruptedIOException || call.isCanceled() ? "TIMEOUT" : "NETWORK");
        } finally {
            if (activeCall == call) activeCall = null;
        }
    }

    public void cancel() {
        Call call = activeCall;
        if (call != null) {
            userCancelledCall = call;
            call.cancel();
        }
    }

    /** 공통 오류 형식 {code, message, retryable, retryAt}의 code. 본문이 없거나 깨지면 HTTP 상태로 대신한다. */
    static String errorCode(ResponseBody body, int status) {
        try {
            if (body != null && body.contentLength() <= 16_384) {
                String code = new JSONObject(body.string()).optString("code", "");
                if (!code.isEmpty()) return code;
            }
        } catch (IOException | JSONException ignored) {
            // 아래 HTTP 상태로 대신한다.
        }
        return "HTTP_" + status;
    }
}
