package kr.doggabi.masil.chat;
import org.junit.Test;
import static org.junit.Assert.*;
public class AiDevConfigTest {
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
}
