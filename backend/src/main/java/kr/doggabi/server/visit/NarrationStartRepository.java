package kr.doggabi.server.visit;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class NarrationStartRepository {
    private final JdbcTemplate jdbc;

    NarrationStartRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    boolean storyBelongsToSite(String siteId, String storyId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM stories WHERE site_id=? AND story_id=?",
                Integer.class, siteId, storyId) == 1;
    }

    void increment(String siteId, String storyId, String day) {
        jdbc.update("""
                INSERT INTO narration_start_counts(site_id, story_id, day, starts) VALUES (?, ?, ?, 1)
                ON CONFLICT(site_id, story_id, day) DO UPDATE SET starts = starts + 1
                """, siteId, storyId, day);
    }
}
