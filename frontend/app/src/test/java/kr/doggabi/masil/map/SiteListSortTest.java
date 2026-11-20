package kr.doggabi.masil.map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.nio.file.Files;
import java.nio.file.Paths;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import kr.doggabi.masil.site.Site;
import kr.doggabi.masil.site.SiteResponse;

public class SiteListSortTest {
    private JSONObject fixture() throws Exception {
        byte[] bytes = Files.readAllBytes(Paths.get("src/debug/assets/sites-dev-v1.json"));
        return new JSONObject(new String(bytes, StandardCharsets.UTF_8));
    }

    @Test public void accuracyRanksExactThenPrefixThenSubstring() throws Exception {
        JSONObject data = fixture();
        JSONArray items = data.getJSONArray("items");
        items.getJSONObject(0).put("name", "옛 의릉");
        items.getJSONObject(1).put("name", "의릉 입구");
        items.getJSONObject(2).put("name", "의릉");
        List<Site> sites = SiteResponse.parse(data.toString(), true).items;
        SiteListSort.Origin center = new SiteListSort.Origin(sites.get(0).lat, sites.get(0).lng);
        List<Site> result = SiteListSort.ACCURACY.ordered(sites, " 의릉 ", center);
        assertEquals(List.of(sites.get(2), sites.get(1), sites.get(0)), result);
    }

    @Test public void distanceModesUseTheirOwnOriginsAndHandleMissingLocation() throws Exception {
        List<Site> sites = SiteResponse.parse(fixture().toString(), true).items;
        SiteVisitLocation first = SiteVisitLocation.resolve(sites.get(0));
        SiteVisitLocation second = SiteVisitLocation.resolve(sites.get(1));
        SiteListSort.Origin center = new SiteListSort.Origin(first.lat, first.lng);
        SiteListSort.Origin user = new SiteListSort.Origin(second.lat, second.lng);
        assertEquals(sites.get(0), SiteListSort.DISTANCE.ordered(sites, "", SiteListSort.Center.MAP.origin(center, user)).get(0));
        assertEquals(sites.get(1), SiteListSort.DISTANCE.ordered(sites, "", SiteListSort.Center.USER.origin(center, user)).get(0));
        assertEquals(center, SiteListSort.Center.MAP.origin(center, null));
        assertNull(SiteListSort.Center.USER.origin(center, null));
    }
}
