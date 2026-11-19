package kr.doggabi.masil.map;

import static org.junit.Assert.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Map;
import org.json.JSONObject;
import org.junit.Test;

public class SiteVisitingInfoTest {
    private String asset() throws Exception {
        return new String(Files.readAllBytes(Paths.get("../../docs/content/site-visiting-info-v1.json")), StandardCharsets.UTF_8);
    }
    private Map<String, SiteVisitingInfo> info() throws Exception { return SiteVisitingInfo.parse(asset()); }

    @Test public void seasonalHoursMatchEachMonthAndEachSite() throws Exception {
        Map<String, SiteVisitingInfo> data = info();
        assertEquals(3, data.size());
        for (int month = 1; month <= 12; month++) {
            boolean winter = month == 1 || month >= 11;
            boolean summer = month >= 6 && month <= 8;
            SiteVisitingInfo.Season j = data.get("JEONGNEUNG").season(month);
            SiteVisitingInfo.Season u = data.get("UIREUNG").season(month);
            assertEquals(winter ? "06:30" : "06:00", j.open);
            assertEquals("09:00", u.open);
            assertEquals(winter ? "17:30" : summer ? "18:30" : "18:00", j.close);
            assertEquals(j.close, u.close);
            assertEquals(winter ? "16:30" : summer ? "17:30" : "17:00", j.lastEntry);
            assertEquals(j.lastEntry, u.lastEntry);
            assertEquals("09:00", data.get("SIMWOOJANG").season(month).open);
            assertEquals("18:00", data.get("SIMWOOJANG").season(month).close);
            assertNull(data.get("SIMWOOJANG").season(month).lastEntry);
        }
        assertEquals("06:30–17:30", data.get("JEONGNEUNG").hoursSummary(11));
        assertEquals("16:30 입장 마감", data.get("JEONGNEUNG").lastEntrySummary(11));
        assertNull(data.get("SIMWOOJANG").lastEntrySummary(11));
        assertEquals("06:30–17:30 · 입장 마감 16:30 · 월 휴무", data.get("JEONGNEUNG").compactHoursSummary(11));
        assertEquals("09:00–18:00 · 연중무휴", data.get("SIMWOOJANG").compactHoursSummary(11));
        assertFalse(data.get("JEONGNEUNG").compactHoursSummary(11).contains("\n"));
        assertTrue(data.get("JEONGNEUNG").hoursDetails().contains("16:30 입장 마감"));
    }
    @Test public void closuresAndFeesAreDetailedWithoutClaimingLiveOpeningStatus() throws Exception {
        for (String id : new String[]{"JEONGNEUNG", "UIREUNG"}) {
            SiteVisitingInfo info = info().get(id);
            assertTrue(info.hoursDetails().contains("첫 번째 비공휴일"));
            assertEquals("일반 1,000원", info.feeSummary());
            String fees = info.feeDetails();
            for (String text : new String[]{"10인 이상", "800원", "성북구 주민 50%", "25~64", "19~64", "24세 이하", "18세 이하", "증빙", "중복", "매주 수요일"})
                assertTrue(text, fees.contains(text));
            assertFalse(fees.contains("마지막 수요일"));
            assertFalse(info.hoursSummary(11).contains("운영 중"));
        }
        assertEquals("무료", info().get("SIMWOOJANG").feeSummary());
        assertTrue(info().get("SIMWOOJANG").regularClosure.contains("연중무휴"));
    }
    @Test public void sourcesAndCheckedDateRemainAssociatedWithCorrectSites() throws Exception {
        for (SiteVisitingInfo info : info().values()) {
            assertEquals("2026-11-20", info.checkedAt);
            assertTrue(info.hoursSourceUrl.startsWith("https://"));
            assertTrue(info.feeSourceUrl.startsWith("https://"));
        }
        assertTrue(info().get("JEONGNEUNG").hoursSourceUrl.contains("R702000000"));
        assertTrue(info().get("UIREUNG").feeSourceUrl.contains("R703000000"));
        assertTrue(info().get("SIMWOOJANG").hoursSourceUrl.contains("KOP001399"));
    }
    @Test public void missingOrOverlappingMonthsAreRejected() throws Exception {
        JSONObject data = new JSONObject(asset());
        data.getJSONArray("items").getJSONObject(0).getJSONArray("seasons").getJSONObject(0)
                .getJSONArray("months").put(0, 1);
        assertThrows(IllegalArgumentException.class, () -> SiteVisitingInfo.parse(data.toString()));
        assertThrows(IllegalArgumentException.class, () -> info().get("JEONGNEUNG").season(13));
    }
}
