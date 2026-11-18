package kr.doggabi.masil.chat;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import kr.doggabi.masil.site.PresenceGate;

/**
 * 질문 API v0.1.0을 HTTP로 호출한다. POST 뒤 PROCESSING이 끝날 때까지 500ms 간격으로 조회한다.
 * 15초 제한은 QuestionController가 지키고, 여기서는 stop() 이후 결과를 버린다.
 * 로그에는 토큰·질문·답변 원문을 남기지 않는다.
 */
public final class HttpQuestionApi implements QuestionApi {

    private static final String TAG = "HttpQuestionApi";
    private static final String PREFIX = "/api/v1/ai";
    private static final long POLL_MS = 500;
    private static final long RESEND_DELAY_MS = 700;
    private static final int RECEIPT_ATTEMPTS = 3;
    private static final int CONNECT_TIMEOUT_MS = 4_000;
    private static final int READ_TIMEOUT_MS = 5_000;

    private final String baseUrl;
    private final QuestionTokenProvider tokens;
    private final PresenceGate presenceGate;
    private final ExecutorService executor = Executors.newCachedThreadPool();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final java.util.concurrent.atomic.AtomicBoolean identityPrepared = new java.util.concurrent.atomic.AtomicBoolean();

    /** Prepare only identity on explicit question-screen entry: no question, quota or RAG call. */
    public void prepareIdentity() {
        if (!(tokens instanceof FirebaseQuestionTokenProvider) || !identityPrepared.compareAndSet(false, true)) return;
        executor.execute(() -> {
            try { tokens.token(true); }
            catch (QuestionTokenProvider.Failure unavailable) {
                // A subsequent explicit send may retry auth; never send or invent an answer here.
                Log.w(TAG, "identity preparation unavailable");
            }
        });
    }

    public HttpQuestionApi(AiDevConfig config, PresenceGate presenceGate) {
        if (config.firebaseAuth) throw new IllegalArgumentException("Firebase token provider required");
        this.baseUrl = config.baseUrl;
        this.tokens = allowed -> config.token;
        this.presenceGate = presenceGate;
    }

    public HttpQuestionApi(String baseUrl, PresenceGate presenceGate, QuestionTokenProvider tokens) {
        if (!QuestionEndpoint.allowed(baseUrl, kr.doggabi.masil.BuildConfig.DEBUG)) throw new IllegalArgumentException("Invalid API origin");
        this.baseUrl = baseUrl.replaceAll("/+$", ""); this.presenceGate = presenceGate; this.tokens = tokens;
    }

    private static final class Response {
        final int code;
        final String body;

        Response(int code, String body) {
            this.code = code;
            this.body = body;
        }

        boolean ok() {
            return code >= 200 && code < 300;
        }
    }

    private final class Task implements Call, Runnable {
        final QuestionRequest request;
        final Callback callback;
        volatile boolean stopped;
        volatile boolean cancelRequested;
        volatile String requestId;

        Task(QuestionRequest request, Callback callback) {
            this.request = request;
            this.callback = callback;
        }

        @Override
        public void stop() {
            stopped = true;
        }

        @Override
        public void cancel() {
            stopped = true;
            cancelRequested = true;
            sendCancel();
        }

        @Override
        public String requestId() {
            return requestId;
        }

        private synchronized void sendCancel() {
            String id = requestId;
            if (id == null) return; // POST 응답 후 다시 확인한다.
            requestId = null;
            executor.execute(() -> {
                try {
                    request("POST", PREFIX + "/questions/" + id + "/cancel", null);
                } catch (IOException e) {
                    Log.w(TAG, "cancel not delivered");
                }
            });
        }

        @Override
        public void run() {
            try {
                // 위치기반서비스 이용약관에 동의하기 전에는 위치를 재지 않는다.
                boolean firebase = tokens instanceof FirebaseQuestionTokenProvider;
                if (firebase && !((FirebaseQuestionTokenProvider) tokens).locationConsent()) {
                    deliver(new QuestionResult(request.clientRequestId, null, AnswerStatus.LOCATION_CONSENT_REQUIRED,
                            null, null, null, false, "AI_LOCATION_CONSENT_REQUIRED", false));
                    return;
                }
                // 현장 여부는 기기 안에서만 판정한다(해설 재생과 같은 승인 지점·반경). 좌표는 서버로 보내지 않는다.
                kr.doggabi.masil.site.Presence presence = presenceGate.currentPresence(request.siteId, () -> stopped);
                if (stopped) return;
                PresenceGate.Verdict verdict = presence == null
                        ? PresenceGate.Verdict.UNVERIFIED : presenceGate.check(request.siteId);
                if (verdict == PresenceGate.Verdict.OFF_SITE) {
                    deliver(new QuestionResult(request.clientRequestId, null, AnswerStatus.NOT_ON_SITE,
                            null, null, null, false, "AI_NOT_ON_SITE", false));
                    return;
                }
                if (verdict != PresenceGate.Verdict.ON_SITE) {
                    deliver(new QuestionResult(request.clientRequestId, null, AnswerStatus.LOCATION_UNVERIFIED,
                            null, null, null, false, "AI_PRESENCE_UNVERIFIED", false));
                    return;
                }
                String body = QuestionJson.questionBody(request);
                Response response;
                try {
                    response = request("POST", PREFIX + "/questions", body, () -> !stopped);
                } catch (IOException lost) {
                    // 응답 유실일 수 있으므로 같은 clientRequestId로 한 번만 다시 확인한다.
                    Thread.sleep(RESEND_DELAY_MS);
                    if (stopped) return;
                    response = request("POST", PREFIX + "/questions", body, () -> !stopped);
                }
                if (!response.ok()) {
                    deliver(QuestionJson.fromFailure(request, response.code, response.body));
                    return;
                }
                JSONObject view = new JSONObject(response.body);
                requestId = view.optString("requestId", null);
                if (cancelRequested) {
                    sendCancel();
                    return;
                }
                while (!stopped && QuestionJson.STATE_PROCESSING.equals(QuestionJson.state(view))) {
                    Thread.sleep(POLL_MS);
                    if (stopped) return;
                    Response poll;
                    try {
                        poll = request("GET", PREFIX + "/questions/" + view.getString("requestId"), null, () -> !stopped);
                    } catch (IOException transient_) {
                        continue; // 15초 안에서는 계속 조회한다.
                    }
                    if (!poll.ok()) {
                        deliver(QuestionJson.fromFailure(request, poll.code, poll.body));
                        return;
                    }
                    view = new JSONObject(poll.body);
                }
                deliver(QuestionJson.fromView(request, view));
            } catch (IOException e) {
                deliver(new QuestionResult(request.clientRequestId, requestId, AnswerStatus.FAILED,
                        null, null, null, false, "NETWORK", true));
            } catch (JSONException e) {
                deliver(new QuestionResult(request.clientRequestId, requestId, AnswerStatus.FAILED,
                        null, null, null, false, "BAD_RESPONSE", false));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }

        private void deliver(QuestionResult result) {
            main.post(() -> {
                if (!stopped) callback.onResult(result);
            });
        }
    }

    @Override
    public Call ask(QuestionRequest request, Callback callback) {
        Task task = new Task(request, callback);
        executor.execute(task);
        return task;
    }

    @Override
    public void acknowledge(QuestionResult result) {
        if (!result.needsReceipt()) return;
        executor.execute(() -> {
            for (int attempt = 1; attempt <= RECEIPT_ATTEMPTS; attempt++) {
                try {
                    Response r = request("POST", PREFIX + "/questions/" + result.requestId + "/receipts",
                            QuestionJson.receiptBody(result.deliveryId));
                    // 같은 deliveryId 재전송은 서버가 중복 차감하지 않으므로 서버 오류만 다시 보낸다.
                    if (r.code < 500) {
                        if (!r.ok()) Log.w(TAG, "receipt rejected: " + r.code);
                        return;
                    }
                } catch (IOException | JSONException e) {
                    Log.w(TAG, "receipt attempt " + attempt + " failed");
                }
                try {
                    Thread.sleep(1_000L * attempt);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        });
    }

    @Override
    public void closeSession(String sessionId) {
        executor.execute(() -> {
            try {
                request("POST", PREFIX + "/sessions/" + sessionId + "/close", null);
            } catch (IOException e) {
                // 전달되지 않아도 서버가 30분 미사용 뒤 세션을 폐기한다.
                Log.w(TAG, "session close not delivered");
            }
        });
    }

    @Override
    public void report(String answerId, String reason, String clientReportId, ReportCallback callback) {
        executor.execute(() -> {
            try {
                String body = new JSONObject()
                        .put("clientReportId", clientReportId)
                        .put("answerId", answerId)
                        .put("reason", reason)
                        .toString();
                Response r = request("POST", PREFIX + "/reports", body);
                if (QuestionJson.reportAccepted(r.code, r.body)) {
                    main.post(callback::onReported);
                } else if (r.code == 404) {
                    main.post(() -> callback.onReportFailed(false));
                } else {
                    main.post(() -> callback.onReportFailed(r.code >= 500));
                }
            } catch (IOException e) {
                main.post(() -> callback.onReportFailed(true));
            } catch (JSONException e) {
                main.post(() -> callback.onReportFailed(false));
            }
        });
    }

    private Response request(String method, String path, String json) throws IOException {
        return request(method, path, json, () -> true);
    }

    private Response request(String method, String path, String json, java.util.function.BooleanSupplier active) throws IOException {
        if (!active.getAsBoolean()) throw new IOException("Request stopped");
        String token;
        try { token = tokens.token("POST".equals(method) && path.equals(PREFIX + "/questions")); }
        catch (QuestionTokenProvider.Failure failure) {
            return new Response(401, "{\"error\":{\"code\":\"" + failure.code + "\",\"retryable\":false}}");
        }
        if (!active.getAsBoolean()) throw new IOException("Request stopped");
        HttpURLConnection connection = (HttpURLConnection) new URL(baseUrl + path).openConnection();
        try {
            connection.setRequestMethod(method);
            connection.setInstanceFollowRedirects(false); // 인증 헤더가 다른 주소로 가지 않게 한다.
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setRequestProperty("Authorization", "Bearer " + token);
            connection.setRequestProperty("Accept", "application/json");
            if (json != null) {
                byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                connection.setFixedLengthStreamingMode(bytes.length);
                try (OutputStream out = connection.getOutputStream()) {
                    out.write(bytes);
                }
            } else if ("POST".equals(method)) {
                connection.setDoOutput(true);
                connection.setFixedLengthStreamingMode(0);
                connection.getOutputStream().close();
            }
            int code = connection.getResponseCode();
            InputStream stream = code >= 400 ? connection.getErrorStream() : connection.getInputStream();
            return new Response(code, stream == null ? "" : readAll(stream));
        } finally {
            connection.disconnect();
        }
    }

    private static String readAll(InputStream in) throws IOException {
        try (InputStream input = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int n;
            while ((n = input.read(buffer)) > 0) out.write(buffer, 0, n);
            return out.toString(StandardCharsets.UTF_8.name());
        }
    }
}
