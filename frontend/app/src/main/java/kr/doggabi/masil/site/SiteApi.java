package kr.doggabi.masil.site;

import java.io.IOException;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.TimeUnit;
import okhttp3.Call;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/** Proposed public GET contract. No auth or location is sent. No fixture fallback on HTTP failure. */
public final class SiteApi implements SiteRepository.Source {
    public static final class Failure extends IOException {
        public final String code;
        public final long retryAtMillis;
        public Failure(String code) { this(code, 0); }
        public Failure(String code, long retryAtMillis) { super(code); this.code = code; this.retryAtMillis = retryAtMillis; }
    }
    private final HttpUrl url;
    private final OkHttpClient client;
    private volatile Call activeCall;
    public SiteApi(String baseUrl) {
        this(baseUrl, false);
    }
    public SiteApi(String baseUrl, boolean debug) {
        this(baseUrl, debug, new OkHttpClient.Builder().callTimeout(10, TimeUnit.SECONDS)
                .retryOnConnectionFailure(false).followRedirects(false).build());
    }
    SiteApi(String baseUrl, boolean debug, OkHttpClient client) {
        HttpUrl base = HttpUrl.parse(baseUrl);
        boolean localDebug = debug && base != null && "http".equals(base.scheme())
                && ("127.0.0.1".equals(base.host()) || "localhost".equals(base.host()));
        if (base == null || (!base.isHttps() && !localDebug) || !base.username().isEmpty() || !base.password().isEmpty()
                || !"/".equals(base.encodedPath()) || base.query() != null || base.fragment() != null) throw new IllegalArgumentException("HTTPS site base URL required");
        this.url = base.resolve("/api/v1/sites"); this.client = client;
    }
    // Package-private transport injection for timeout/error tests. Release configuration requires HTTPS.
    SiteApi(HttpUrl url, OkHttpClient client) { this.url = url; this.client = client; }
    @Override public String load() throws IOException {
        Call call = client.newCall(new Request.Builder().url(url).header("Accept", "application/json").get().build());
        activeCall = call;
        try (Response response = call.execute()) {
            if (!response.isSuccessful()) {
                throw new Failure("HTTP_" + response.code(), response.code() == 429 ? retryAt(response.header("Retry-After")) : 0);
            }
            ResponseBody body = response.body();
            if (body == null || body.contentLength() > 1_000_000) throw new Failure("INVALID_RESPONSE");
            // Bound unknown-length and chunked bodies as well as Content-Length.
            if (body.source().request(1_000_001)) throw new Failure("INVALID_RESPONSE");
            return body.string();
        } finally { if (activeCall == call) activeCall = null; }
    }
    @Override public void cancel() { Call call = activeCall; if (call != null) call.cancel(); }
    static long retryAt(String header) {
        if (header == null) return 0;
        try {
            long seconds = Long.parseLong(header.trim());
            return Math.addExact(System.currentTimeMillis(), Math.multiplyExact(Math.max(0, seconds), 1000));
        } catch (Exception ignored) {
            try { return ZonedDateTime.parse(header, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli(); }
            catch (Exception e) { return 0; }
        }
    }
}
