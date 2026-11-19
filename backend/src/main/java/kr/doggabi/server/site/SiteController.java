package kr.doggabi.server.site;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;

/** 공개 탐색용 DB 스냅샷. 현장 판정·재생 자격과 별개이며 인증·위치를 요구하지 않는다. */
@RestController
public class SiteController {
    private final JdbcTemplate jdbc;

    private final PublicVisitingCatalog visiting;
    public SiteController(JdbcTemplate jdbc, PublicVisitingCatalog visiting) { this.jdbc = jdbc; this.visiting = visiting; }

    public record Story(String storyId, String title) { }
    public record Site(String siteId, String name, double lat, double lng, String categoryCode,
                       String persona, String coordinateStatus, Story story, tools.jackson.databind.JsonNode visitingInfo) { }
    public record Snapshot(int schemaVersion, String contentVersion, List<Site> items) { }

    @GetMapping("/api/v1/sites")
    public Snapshot sites() {
        // seq 998·999 등 연동 검사용 이야기는 공개 목록에 포함하지 않는다.
        List<Site> items = jdbc.query("""
                SELECT s.site_id, s.name, s.lat, s.lng, s.persona, s.coordinate_status,
                       st.story_id, st.title
                FROM sites s LEFT JOIN stories st ON st.site_id = s.site_id AND st.seq = 1
                WHERE s.site_id IN ('JEONGNEUNG', 'UIREUNG', 'SIMWOOJANG')
                ORDER BY CASE s.site_id WHEN 'JEONGNEUNG' THEN 1 WHEN 'UIREUNG' THEN 2 ELSE 3 END
                """, (rs, i) -> {
            String id = rs.getString("site_id");
            String storyId = rs.getString("story_id");
            return new Site(id, rs.getString("name"), rs.getDouble("lat"), rs.getDouble("lng"),
                    id.equals("SIMWOOJANG") ? "HISTORIC_SPACE" : "ROYAL_TOMB",
                    rs.getString("persona"), rs.getString("coordinate_status"),
                    storyId == null ? null : new Story(storyId, rs.getString("title")), visiting.forSite(id));
        });
        return new Snapshot(1, version(items), items);
    }

    private static String version(List<Site> items) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            // 길이 접두사로 필드 경계를 보존해 제목·좌표·이야기 변경마다 캐시 버전도 바뀐다.
            for (Site s : items) {
                for (String field : new String[]{s.siteId(), s.name(), Double.toString(s.lat()),
                        Double.toString(s.lng()), s.categoryCode(), s.persona(), s.coordinateStatus(),
                        s.story() == null ? "" : s.story().storyId(), s.story() == null ? "" : s.story().title(),
                        s.visitingInfo().toString()}) {
                    byte[] bytes = field.getBytes(StandardCharsets.UTF_8);
                    digest.update(Integer.toString(bytes.length).getBytes(StandardCharsets.UTF_8));
                    digest.update((byte) ':');
                    digest.update(bytes);
                }
            }
            return "sites-v1-" + HexFormat.of().formatHex(digest.digest()).substring(0, 16);
        } catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
}
