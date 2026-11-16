package kr.doggabi.masil.chat;

import org.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.*;

public class AiDevConfigTest {
    @org.junit.Test public void legacyCoordinatesDoNotOverrideDeviceGps() throws Exception {
        org.junit.Assert.assertFalse(AiDevConfig.parse(root().toString()).syntheticPresence);
        org.junit.Assert.assertTrue(AiDevConfig.parse(root().put("presenceMode", "synthetic").toString()).syntheticPresence);
    }

    private String config(String auth, String url) {
        return "{\"baseUrl\":\""+url+"\",\"auth\":"+auth+",\"siteId\":\"JEONGNEUNG\",\"storyId\":\"story\",\"presence\":{\"latitude\":37,\"longitude\":127,\"accuracyMeters\":10}}";
    }
    @Test public void firebaseModeHasNoStoredCredential() throws Exception {
        AiDevConfig value = AiDevConfig.parse(config("{\"mode\":\"firebase\"}", "http://127.0.0.1:8080"));
        assertTrue(value.firebaseAuth); assertNull(value.token);
    }
    @Test public void legacyGuardedDevelopmentModeIsExplicitlySeparate() throws Exception {
        AiDevConfig value = AiDevConfig.parse(config("{\"developmentToken\":\"fixture-only\"}", "http://127.0.0.1:8080"));
        assertFalse(value.firebaseAuth); assertEquals("fixture-only", value.token);
    }
    @Test(expected=IllegalArgumentException.class) public void userInfoIsRejected() throws Exception {
        AiDevConfig.parse(config("{\"mode\":\"firebase\"}","http://localhost:8080@evil.example"));
    }
    @Test(expected=IllegalArgumentException.class) public void unknownAuthModeIsRejected() throws Exception {
        AiDevConfig.parse(config("{\"mode\":\"unknown\"}","http://localhost:8080"));
    }

    private JSONObject root() throws Exception {
        return new JSONObject().put("baseUrl", "http://127.0.0.1:8080")
                .put("auth", new JSONObject().put("mode", "firebase"));
    }

    private JSONObject point(double latitude, double longitude) throws Exception {
        return new JSONObject().put("latitude", latitude).put("longitude", longitude)
                .put("accuracyMeters", 8);
    }

    @Test public void registeredPlacesUseTheirOwnCoordinatesIncludingAFuturePlace() throws Exception {
        JSONObject places = new JSONObject().put("JEONGNEUNG", point(37.60, 127.00))
                .put("UIREUNG", point(37.61, 127.05))
                .put("SIMWOOJANG", point(37.59, 127.01))
                .put("FUTURE_SITE", point(35.1, 129.1));
        AiDevConfig config = AiDevConfig.parse(root().put("presenceBySite", places).toString());
        assertEquals(37.60, config.presenceForSite("JEONGNEUNG").latitude, 0);
        assertEquals(127.05, config.presenceForSite("UIREUNG").longitude, 0);
        assertEquals(37.59, config.presenceForSite("SIMWOOJANG").latitude, 0);
        assertEquals(35.1, config.presenceForSite("FUTURE_SITE").latitude, 0);
        assertNull(config.presenceForSite("UNCONFIGURED_SITE"));
    }

    @Test public void legacySinglePlaceDoesNotSupplyCoordinatesForAnotherPlace() throws Exception {
        AiDevConfig config = AiDevConfig.parse(root().put("siteId", "SIMWOOJANG")
                .put("storyId", "SIMWOOJANG-01").put("presence", point(37.59, 127.01)).toString());
        assertNotNull(config.presenceForSite("SIMWOOJANG"));
        assertNull(config.presenceForSite("JEONGNEUNG"));
        assertNull(config.presenceForSite("UIREUNG"));
    }

    @Test public void explicitSiteMapOverridesOnlyTheSameLegacySite() throws Exception {
        AiDevConfig config = AiDevConfig.parse(root().put("siteId", "SIMWOOJANG")
                .put("storyId", "SIMWOOJANG-01").put("presence", point(37, 127))
                .put("presenceBySite", new JSONObject().put("SIMWOOJANG", point(37.59, 127.01)))
                .toString());
        assertEquals(37.59, config.presenceForSite("SIMWOOJANG").latitude, 0);
        assertNull(config.presenceForSite("JEONGNEUNG"));
    }

    @Test public void missingPointsDoNotCreateAnOnSiteDefault() throws Exception {
        AiDevConfig config = AiDevConfig.parse(root().toString());
        assertNull(config.presenceForSite("JEONGNEUNG"));
    }

    @Test(expected = IllegalArgumentException.class)
    public void invalidCoordinatesAreRejected() throws Exception {
        AiDevConfig.parse(root().put("presenceBySite",
                new JSONObject().put("NEW_SITE", point(91, 127))).toString());
    }
}
