package kr.doggabi.masil.voice;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.fail;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import okio.Buffer;

public class VoiceApiTest {

    private MockWebServer server;
    private VoiceApi api;

    @Before
    public void setUp() throws Exception {
        server = new MockWebServer();
        server.start();
        api = new VoiceApi(server.url("/api/v1/voice/speech"), new OkHttpClient.Builder().build());
    }

    @After
    public void tearDown() throws Exception {
        server.shutdown();
    }

    private static byte[] wav() {
        byte[] bytes = new byte[64];
        bytes[0] = 'R';
        bytes[1] = 'I';
        bytes[2] = 'F';
        bytes[3] = 'F';
        return bytes;
    }

    @Test
    public void postsTextWithFirebaseTokenAndReturnsWav() throws Exception {
        server.enqueue(new MockResponse().setHeader("Content-Type", "audio/wav").setBody(new Buffer().write(wav())));

        byte[] audio = api.speech("id-token", "JEONGNEUNG", "정릉은 신덕왕후의 무덤입니다.", 5_000);

        assertArrayEquals(wav(), audio);
        RecordedRequest request = server.takeRequest();
        assertEquals("/api/v1/voice/speech", request.getPath());
        assertEquals("Bearer id-token", request.getHeader("Authorization"));
        JSONObject body = new JSONObject(request.getBody().readUtf8());
        assertEquals("JEONGNEUNG", body.getString("siteId"));
        assertEquals("정릉은 신덕왕후의 무덤입니다.", body.getString("text"));
        assertFalse(body.has("language")); // 한국어는 언어 칸을 보내지 않는다.
    }

    @Test
    public void sendsTheAnswerLanguageForOtherLanguages() throws Exception {
        server.enqueue(new MockResponse().setHeader("Content-Type", "audio/wav").setBody(new Buffer().write(wav())));

        api.speech("id-token", "UIREUNG", "I took the throne in 1720.", "en", 5_000);

        assertEquals("en", new JSONObject(server.takeRequest().getBody().readUtf8()).getString("language"));
    }

    @Test
    public void reportsServerErrorCode() {
        server.enqueue(new MockResponse().setResponseCode(429).setHeader("Content-Type", "application/json")
                .setBody("{\"code\":\"VOICE_RATE_LIMIT\",\"message\":\"m\",\"retryable\":true,\"retryAt\":null}"));
        VoiceApi.Failure failure = assertThrows(VoiceApi.Failure.class,
                () -> api.speech("t", "JEONGNEUNG", "문장", 5_000));
        assertEquals("VOICE_RATE_LIMIT", failure.code);

        server.enqueue(new MockResponse().setResponseCode(503));
        failure = assertThrows(VoiceApi.Failure.class, () -> api.speech("t", "JEONGNEUNG", "문장", 5_000));
        assertEquals("HTTP_503", failure.code);
    }

    @Test
    public void rejectsNonAudioResponse() {
        server.enqueue(new MockResponse().setHeader("Content-Type", "text/html").setBody("<html>"));
        VoiceApi.Failure failure = assertThrows(VoiceApi.Failure.class,
                () -> api.speech("t", "JEONGNEUNG", "문장", 5_000));
        assertEquals("INVALID_RESPONSE", failure.code);
    }

    /** 클라이언트의 개별 읽기 제한(기본 10초)보다 오래 걸려도 남은 기한 안이면 끝까지 기다린다. */
    @Test
    public void waitsForWholeBudgetEvenPastClientReadTimeout() throws Exception {
        VoiceApi strict = new VoiceApi(server.url("/api/v1/voice/speech"),
                new OkHttpClient.Builder().readTimeout(200, TimeUnit.MILLISECONDS).build());
        server.enqueue(new MockResponse().setHeader("Content-Type", "audio/wav")
                .setBody(new Buffer().write(wav())).setHeadersDelay(700, TimeUnit.MILLISECONDS));
        assertArrayEquals(wav(), strict.speech("t", "JEONGNEUNG", "문장", 3_000));
    }

    @Test
    public void timesOutWithinGivenBudget() {
        server.enqueue(new MockResponse().setHeader("Content-Type", "audio/wav")
                .setBody(new Buffer().write(wav())).setHeadersDelay(2, TimeUnit.SECONDS));
        VoiceApi.Failure failure = assertThrows(VoiceApi.Failure.class,
                () -> api.speech("t", "JEONGNEUNG", "문장", 300));
        assertEquals("TIMEOUT", failure.code);
    }

    @Test
    public void allowsHttpOnlyForLoopbackInDebug() {
        new VoiceApi("https://voice.example.com/", false);
        new VoiceApi("http://127.0.0.1:8080/", true);
        new VoiceApi("http://localhost:8080/", true);
        for (String[] bad : new String[][]{
                {"http://127.0.0.1:8080/", "false"},       // 정식 빌드는 HTTP 불가
                {"http://192.168.0.10:8080/", "true"},     // loopback 아닌 HTTP
                {"https://voice.example.com/api/", "false"}, // 경로 포함
                {"not a url", "true"}}) {
            try {
                new VoiceApi(bad[0], Boolean.parseBoolean(bad[1]));
                fail("accepted " + bad[0]);
            } catch (IllegalArgumentException expected) {
                // ok
            }
        }
    }
}
