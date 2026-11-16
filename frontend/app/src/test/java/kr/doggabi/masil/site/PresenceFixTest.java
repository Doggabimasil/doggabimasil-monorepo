package kr.doggabi.masil.site;
import org.junit.Test;
import static org.junit.Assert.*;
public class PresenceFixTest {
    private final long now = 1_800_000_000_000L;
    @Test public void acceptsFreshEmulatorOrDeviceFix() {
        assertTrue(PresenceFix.usable(37.60218,127.00566,10,1000,now-1000,now));
    }
    @Test public void rejectsStaleFutureAndImpreciseFixes() {
        assertFalse(PresenceFix.usable(37.60218,127.00566,51,1000,now-1000,now));
        assertFalse(PresenceFix.usable(37.60218,127.00566,10,21000,now-21000,now));
        assertFalse(PresenceFix.usable(37.60218,127.00566,10,-1,now,now));
        assertFalse(PresenceFix.usable(37.60218,127.00566,10,0,now+5001,now));
        assertFalse(PresenceFix.usable(37.60218,127.00566,10,0,now-21000,now));
        assertFalse(PresenceFix.usable(Double.NaN,127.00566,10,0,now,now));
        assertFalse(PresenceFix.usable(37.60218,127.00566,Double.NaN,0,now,now));
    }
}
