package kr.doggabi.masil.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;

public class AppAssetsTest {

    @Test
    public void aParsedValueIsKeptAndNotParsedAgain() {
        AtomicInteger calls = new AtomicInteger();
        Object first = AppAssets.parsed("test/kept", () -> { calls.incrementAndGet(); return new Object(); }, null);
        Object second = AppAssets.parsed("test/kept", () -> { calls.incrementAndGet(); return new Object(); }, null);
        assertSame(first, second);
        assertEquals(1, calls.get());
    }

    @Test
    public void aFailureIsNotKeptSoTheNextCallTriesAgain() {
        String fallback = "fallback";
        assertSame(fallback, AppAssets.parsed("test/retry", () -> { throw new java.io.IOException("missing"); }, fallback));
        assertEquals("loaded", AppAssets.parsed("test/retry", () -> "loaded", fallback));
    }

    @Test
    public void differentKeysKeepDifferentValues() {
        assertEquals("ko", AppAssets.parsed("test/lang@null", () -> "ko", null));
        assertEquals("en", AppAssets.parsed("test/lang@en", () -> "en", null));
    }

    @Test
    public void streamsReadEverythingAsUtf8() throws Exception {
        String text = "의릉 · Uireung · 懿陵 ".repeat(2000);
        assertEquals(text, Streams.utf8(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8))));
    }
}
