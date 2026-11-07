package kr.doggabi.masil.chat;
import org.junit.Test;
import static org.junit.Assert.*;
public class QuestionEndpointTest {
    @Test public void onlyConfiguredSecureOriginOrDebugLoopbackIsAllowed() {
        assertTrue(QuestionEndpoint.allowed("https://api.example.org", false));
        assertTrue(QuestionEndpoint.allowed("http://127.0.0.1:8080/", true));
        assertTrue(QuestionEndpoint.allowed("http://localhost:8080", true));
        assertFalse(QuestionEndpoint.allowed("http://127.0.0.1:8080", false));
        assertFalse(QuestionEndpoint.allowed("http://example.org", true));
        assertFalse(QuestionEndpoint.allowed("https://user:secret@example.org", true));
        assertFalse(QuestionEndpoint.allowed("https://example.org?redirect=evil", true));
        assertFalse(QuestionEndpoint.allowed("https://example.org#fragment", true));
        assertFalse(QuestionEndpoint.allowed("https://example.org/path", true));
        assertFalse(QuestionEndpoint.allowed("file:///tmp/api", true));
        assertFalse(QuestionEndpoint.allowed("", true));
    }
}
