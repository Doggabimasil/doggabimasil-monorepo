package kr.doggabi.masil.map;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class MyLocationRouteUriTest {
    @Test
    public void handsOffOnlyTheDestinationToNaverMap() {
        for (DirectionsMode mode : DirectionsMode.values()) {
            String uri = SiteDirections.myLocationRouteUri(mode, 37.6021, 127.0056, "정릉", "kr.doggabi.masil");
            assertTrue(uri.startsWith("nmap://route/"));
            assertTrue(uri.contains("dlat=37.6021") && uri.contains("dlng=127.0056"));
            // No start point: Naver Map uses the device location inside its own app.
            assertFalse(uri.contains("slat=") || uri.contains("slng="));
            assertFalse(uri.contains(" "));
        }
        assertTrue(SiteDirections.myLocationRouteUri(DirectionsMode.WALK, 1, 2, "a", "p").startsWith("nmap://route/walk?"));
        assertTrue(SiteDirections.myLocationRouteUri(DirectionsMode.DRIVE, 1, 2, "a", "p").startsWith("nmap://route/car?"));
        assertTrue(SiteDirections.myLocationRouteUri(DirectionsMode.TRANSIT, 1, 2, "a", "p").startsWith("nmap://route/public?"));
    }
}
