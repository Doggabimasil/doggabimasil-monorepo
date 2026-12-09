package kr.doggabi.masil.site;

import org.junit.Test;
import java.io.InterruptedIOException;
import java.util.concurrent.TimeUnit;
import okhttp3.OkHttpClient;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.RecordedRequest;
import static org.junit.Assert.*;

public class SiteApiTest {
    @Test public void publicGetSendsNoAuthLocationOrRequestBody() throws Exception {
        try (MockWebServer server = new MockWebServer()) {
            server.enqueue(new MockResponse().setBody(SiteDataTest.fixture()));
            SiteApi api = new SiteApi(server.url("/api/v1/sites"), new OkHttpClient());
            assertEquals(3, SiteResponse.parse(api.load(), true).items.size());
            RecordedRequest request = server.takeRequest();
            assertEquals("GET", request.getMethod()); assertEquals("/api/v1/sites", request.getPath());
            assertNull(request.getHeader("Authorization")); assertEquals(0, request.getBodySize());
        }
    }
    @Test public void rejectsBadConfigurationAndPropagates429WithoutRetry() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> new SiteApi("http://example.com"));
        assertThrows(IllegalArgumentException.class, () -> new SiteApi("https://example.com/ignored-path"));
        assertThrows(IllegalArgumentException.class, () -> new SiteApi("https://user:secret@example.com"));
        try (MockWebServer server = new MockWebServer()) {
            server.enqueue(new MockResponse().setResponseCode(429).setHeader("Retry-After", "60"));
            SiteApi api = new SiteApi(server.url("/api/v1/sites"), new OkHttpClient());
            SiteApi.Failure failure = assertThrows(SiteApi.Failure.class, api::load);
            assertEquals("HTTP_429", failure.code); assertTrue(failure.retryAtMillis > System.currentTimeMillis() + 55_000);
            assertEquals(1, server.getRequestCount());
        }
    }
    @Test public void debugLoopbackUsesThePublicRouteButReleaseRejectsHttp() throws Exception {
        try (MockWebServer server = new MockWebServer()) {
            server.start(java.net.InetAddress.getByName("127.0.0.1"), 0);
            server.enqueue(new MockResponse().setBody(SiteDataTest.fixture()));
            String base = "http://127.0.0.1:" + server.getPort() + "/";
            SiteResponse response = SiteResponse.parse(new SiteApi(base, true).load(), true);
            assertEquals("JEONGNEUNG-01", response.items.get(0).story.storyId);
            assertEquals("/api/v1/sites", server.takeRequest().getPath());
            assertThrows(IllegalArgumentException.class, () -> new SiteApi(base, false));
        }
        assertThrows(IllegalArgumentException.class, () -> new SiteApi("http://example.com", true));
        assertThrows(IllegalArgumentException.class, () -> new SiteApi("http://127.0.0.1.evil.example", true));
    }
    @Test public void callDeadlineIncludesDelayedBody() throws Exception {
        try (MockWebServer server = new MockWebServer()) {
            server.enqueue(new MockResponse().setBody("{}").setBodyDelay(700, TimeUnit.MILLISECONDS));
            SiteApi api = new SiteApi(server.url("/api/v1/sites"), new OkHttpClient.Builder().callTimeout(100, TimeUnit.MILLISECONDS).build());
            assertThrows(InterruptedIOException.class, api::load);
        }
    }
}
