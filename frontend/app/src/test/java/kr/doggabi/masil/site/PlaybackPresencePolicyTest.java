package kr.doggabi.masil.site;

import org.junit.Test;
import org.json.JSONObject;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import static org.junit.Assert.*;
import static kr.doggabi.masil.site.PresenceGate.Verdict.*;

public class PlaybackPresencePolicyTest {
    private final long now = Instant.parse("2026-11-16T10:00:00Z").toEpochMilli();
    private String approved() throws Exception {
        Path dir = Path.of(System.getProperty("user.dir")).toAbsolutePath();
        while (dir != null) {
            Path file = dir.resolve("docs/handoffs/fixtures/presence.json");
            if (Files.exists(file)) return new String(Files.readAllBytes(file), java.nio.charset.StandardCharsets.UTF_8);
            dir = dir.getParent();
        }
        throw new AssertionError("Reviewed presence policy missing");
    }
    private Presence fix(double lat, double lng, double accuracy, long offset) {
        return new Presence(lat, lng, accuracy, Instant.ofEpochMilli(now + offset).toString());
    }
    @Test public void reviewedThreeSitesAndSelectedSiteAreRespected() throws Exception {
        PlaybackPresencePolicy p = new PlaybackPresencePolicy(approved());
        Presence jeong = fix(37.60218,127.00566,5,0);
        assertEquals(ON_SITE,p.check("JEONGNEUNG",jeong,now));
        assertEquals(OFF_SITE,p.check("UIREUNG",jeong,now));
        assertEquals(ON_SITE,p.check("UIREUNG",fix(37.6038,127.0573,5,0),now));
        assertEquals(ON_SITE,p.check("SIMWOOJANG",fix(37.593615,126.991672,5,0),now));
        assertEquals(OFF_SITE,p.check("JEONGNEUNG",fix(37,127,5,0),now));
    }
    @Test public void untrustedFixCannotAuthorize() throws Exception {
        PlaybackPresencePolicy p = new PlaybackPresencePolicy(approved());
        assertEquals(UNVERIFIED,p.check("JEONGNEUNG",null,now));
        assertEquals(UNVERIFIED,p.check("JEONGNEUNG",fix(37.60218,127.00566,51,0),now));
        assertEquals(UNVERIFIED,p.check("JEONGNEUNG",fix(37.60218,127.00566,5,-31000),now));
        assertEquals(UNVERIFIED,p.check("JEONGNEUNG",fix(37.60218,127.00566,5,6000),now));
        assertEquals(UNVERIFIED,p.check("JEONGNEUNG",fix(Double.NaN,127.00566,5,0),now));
        assertEquals(UNVERIFIED,p.check("MISSING",fix(37.60218,127.00566,5,0),now));
    }
    @Test public void unapprovedAndMalformedPoliciesFailClosed() throws Exception {
        JSONObject j = new JSONObject(approved());
        Presence f = fix(37.60218,127.00566,5,0);
        j.put("approved",false);
        assertEquals(UNVERIFIED,new PlaybackPresencePolicy(j.toString()).check("JEONGNEUNG",f,now));
        assertEquals(UNVERIFIED,new PlaybackPresencePolicy("{}").check("JEONGNEUNG",f,now));
        j.put("approved",true);
        j.getJSONObject("sites").getJSONArray("JEONGNEUNG").getJSONObject(0).put("radiusMeters",-1);
        assertEquals(UNVERIFIED,new PlaybackPresencePolicy(j.toString()).check("JEONGNEUNG",f,now));
    }
    @Test public void anyCircleCanAuthorizeButOutsideUnionCannot() throws Exception {
        PlaybackPresencePolicy p = new PlaybackPresencePolicy("{\"approved\":true,\"maxAccuracyMeters\":50,\"maxAgeSeconds\":30,\"maxFutureSkewSeconds\":5,\"sites\":{\"TEST\":[{\"latitude\":37,\"longitude\":127,\"radiusMeters\":100},{\"latitude\":38,\"longitude\":127,\"radiusMeters\":100}]}}");
        assertEquals(ON_SITE,p.check("TEST",fix(38,127,5,0),now));
        assertEquals(OFF_SITE,p.check("TEST",fix(37.5,127,5,0),now));
    }
}
