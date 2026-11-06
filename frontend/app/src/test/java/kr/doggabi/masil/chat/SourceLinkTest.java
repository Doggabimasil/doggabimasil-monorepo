package kr.doggabi.masil.chat;

import org.junit.Test;
import static org.junit.Assert.*;

public class SourceLinkTest {
    @Test public void opensOnlyAbsoluteWebLinks() {
        assertTrue(SourceLink.canOpen("https://www.heritage.go.kr/doc?id=1#section"));
        assertTrue(SourceLink.canOpen("http://example.org/document"));
        for (String value : new String[]{null, "", "relative/path", "https:", "https:///doc",
                "javascript:alert(1)", "file:///etc/passwd", "content://documents/1", "intent://app",
                "https://user:password@example.org", "https://example.org/a b"}) {
            assertFalse(String.valueOf(value), SourceLink.canOpen(value));
        }
    }
}
