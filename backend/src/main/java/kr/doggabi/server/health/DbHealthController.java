package kr.doggabi.server.health;

import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

// 내부 스키마 정보를 보여주므로 로컬 개발(local 프로필)에서만 등록한다.
@Profile("local")
@RestController
public class DbHealthController {

    private final JdbcTemplate jdbc;

    public DbHealthController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // GET /api/health/db → 테이블 목록, FK·WAL 설정, 유적지 수 확인용
    @GetMapping("/api/health/db")
    public Map<String, Object> dbHealth() {
        List<String> tables = jdbc.queryForList(
                "SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' ORDER BY name",
                String.class);
        Integer foreignKeys = jdbc.queryForObject("PRAGMA foreign_keys", Integer.class);
        String journalMode = jdbc.queryForObject("PRAGMA journal_mode", String.class);
        Integer siteCount = jdbc.queryForObject("SELECT COUNT(*) FROM sites", Integer.class);

        return Map.of(
                "tables", tables,          // 8개 + flyway_schema_history 기대
                "foreignKeys", foreignKeys, // 1 이어야 함
                "journalMode", journalMode, // wal 이어야 함
                "siteCount", siteCount      // 3 이어야 함
        );
    }
}
