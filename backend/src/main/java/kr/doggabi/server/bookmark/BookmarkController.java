package kr.doggabi.server.bookmark;

import kr.doggabi.server.auth.CurrentMember;
import kr.doggabi.server.common.ApiException;
import kr.doggabi.server.member.Member;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** 인증 완료 회원의 장소 북마크. 위치·청취 기록·AI 생성은 요구하거나 변경하지 않는다. */
@RestController
@RequestMapping("/api/v1/bookmarks")
public class BookmarkController {
    private static final List<String> SITES = List.of("JEONGNEUNG", "UIREUNG", "SIMWOOJANG");
    private final JdbcTemplate jdbc;

    public BookmarkController(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public record Item(String siteId, String name, String categoryCode, String persona, String savedAt) { }
    public record Listing(List<Item> items) { }
    public record State(String siteId, boolean saved, String savedAt) { }

    @GetMapping
    public Listing list(@CurrentMember Member member) {
        return new Listing(jdbc.query("""
                SELECT s.site_id, s.name, s.persona, b.saved_at
                FROM site_bookmarks b JOIN sites s ON s.site_id=b.site_id
                WHERE b.uid=? AND s.site_id IN ('JEONGNEUNG','UIREUNG','SIMWOOJANG')
                ORDER BY b.saved_at DESC, s.site_id
                """, (rs, i) -> new Item(rs.getString("site_id"), rs.getString("name"),
                        "SIMWOOJANG".equals(rs.getString("site_id")) ? "HISTORIC_SPACE" : "ROYAL_TOMB",
                        rs.getString("persona"), rs.getString("saved_at")), member.uid()));
    }

    @GetMapping("/{siteId}")
    public State status(@CurrentMember Member member, @PathVariable String siteId) {
        requireSite(siteId);
        return state(member.uid(), siteId);
    }

    /** 같은 저장 재전송은 최초 저장일을 그대로 유지한다. */
    @PutMapping("/{siteId}")
    @Transactional
    public State save(@CurrentMember Member member, @PathVariable String siteId) {
        requireSite(siteId);
        jdbc.update("INSERT INTO site_bookmarks(uid,site_id) VALUES(?,?) ON CONFLICT(uid,site_id) DO NOTHING",
                member.uid(), siteId);
        return state(member.uid(), siteId);
    }

    /** 다른 UID의 기록에는 접근하지 않으며 이미 해제한 요청도 성공 상태를 반환한다. */
    @DeleteMapping("/{siteId}")
    public State remove(@CurrentMember Member member, @PathVariable String siteId) {
        requireSite(siteId);
        jdbc.update("DELETE FROM site_bookmarks WHERE uid=? AND site_id=?", member.uid(), siteId);
        return new State(siteId, false, null);
    }

    private State state(String uid, String siteId) {
        List<String> dates = jdbc.queryForList("SELECT saved_at FROM site_bookmarks WHERE uid=? AND site_id=?",
                String.class, uid, siteId);
        return new State(siteId, !dates.isEmpty(), dates.isEmpty() ? null : dates.get(0));
    }

    private void requireSite(String siteId) {
        if (!SITES.contains(siteId) || jdbc.queryForObject("SELECT COUNT(*) FROM sites WHERE site_id=?",
                Integer.class, siteId) != 1) {
            throw new ApiException(HttpStatus.NOT_FOUND, "BOOKMARK_SITE_NOT_FOUND", "없는 장소예요.");
        }
    }
}
