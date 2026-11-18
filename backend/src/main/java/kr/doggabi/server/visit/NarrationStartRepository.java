package kr.doggabi.server.visit;

import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
final class NarrationStartRepository {
    record Visit(long id, String siteId, String storyId, String startedAt) { }

    private final JdbcTemplate jdbc;

    NarrationStartRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    boolean storyBelongsToSite(String siteId, String storyId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM stories WHERE site_id=? AND story_id=?",
                Integer.class, siteId, storyId) == 1;
    }

    boolean siteExists(String siteId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM sites WHERE site_id=?", Integer.class, siteId) == 1;
    }

    boolean insert(String uid, NarrationStartRequest request) {
        return jdbc.update("""
                INSERT OR IGNORE INTO visits(uid, site_id, story_id, client_start_id)
                VALUES (?, ?, ?, ?)
                """, uid, request.siteId(), request.storyId(), request.eventId()) == 1;
    }

    Visit find(String uid, String eventId) {
        List<Visit> rows = jdbc.query("""
                SELECT visit_id, site_id, story_id, started_at
                FROM visits WHERE uid=? AND client_start_id=?
                """, (rs, row) -> new Visit(rs.getLong("visit_id"), rs.getString("site_id"),
                rs.getString("story_id"), rs.getString("started_at")), uid, eventId);
        return rows.isEmpty() ? null : rows.get(0);
    }
}
