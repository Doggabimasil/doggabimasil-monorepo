package kr.doggabi.masil.bookmark;

import org.json.JSONException;
import org.junit.Test;
import static org.junit.Assert.*;

/** 서버 실패·잘못된 장소를 빈 목록이나 저장 성공으로 바꾸지 않는 계약. */
public class BookmarkApiTest {
    @Test public void emptyAndSavedListingsRemainDistinct() throws Exception {
        assertTrue(BookmarkApi.items("{\"items\":[]}").isEmpty());
        var items=BookmarkApi.items("{\"items\":[{\"siteId\":\"UIREUNG\",\"name\":\"의릉\","
                +"\"categoryCode\":\"ROYAL_TOMB\",\"persona\":\"경종\",\"savedAt\":\"2026-11-12T00:00:00Z\"}]}");
        assertEquals(1,items.size());assertEquals("UIREUNG",items.get(0).siteId);
        assertEquals("의릉",items.get(0).name);
    }
    @Test public void failedOrMismatchedResponsesCannotLookLikeSuccessfulEmptyState() throws Exception {
        for(String text:new String[]{"{}","unavailable","{\"items\":[{\"siteId\":\"UNKNOWN\"}]}"}) {
            try { BookmarkApi.items(text);fail("Bad listing accepted"); } catch(JSONException expected) { }
        }
        try { BookmarkApi.state("{\"siteId\":\"UIREUNG\",\"saved\":false}","JEONGNEUNG");
            fail("Another place response accepted"); } catch(JSONException expected) { }
        try { BookmarkApi.state("{\"siteId\":\"JEONGNEUNG\",\"saved\":true}","JEONGNEUNG");
            fail("Incomplete save response accepted"); } catch(JSONException expected) { }
    }
    @Test public void saveAndRemovalReadTheActualServerState() throws Exception {
        assertTrue(BookmarkApi.state("{\"siteId\":\"JEONGNEUNG\",\"saved\":true,"
                +"\"savedAt\":\"2026-11-12T00:00:00Z\"}","JEONGNEUNG").saved);
        var removed=BookmarkApi.state("{\"siteId\":\"JEONGNEUNG\",\"saved\":false,\"savedAt\":null}","JEONGNEUNG");
        assertFalse(removed.saved);assertNull(removed.savedAt);
    }
    @Test public void authenticationAndTransportFailuresStaySeparate() {
        assertEquals(BookmarkApi.Outcome.LOGIN_REQUIRED,BookmarkApi.error(401,""));
        assertEquals(BookmarkApi.Outcome.EMAIL_NOT_VERIFIED,BookmarkApi.error(403,"{\"code\":\"AUTH_EMAIL_NOT_VERIFIED\"}"));
        assertEquals(BookmarkApi.Outcome.ACCOUNT_DELETING,BookmarkApi.error(403,"{\"code\":\"AUTH_ACCOUNT_DELETING\"}"));
        assertEquals(BookmarkApi.Outcome.FAILED,BookmarkApi.error(503,"{\"code\":\"AUTH_VERIFICATION_UNAVAILABLE\"}"));
        assertEquals(BookmarkApi.Outcome.FAILED,BookmarkApi.error(0,""));
    }
}
