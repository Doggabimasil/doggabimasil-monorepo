package kr.doggabi.server.db;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.util.UUID;
import static org.assertj.core.api.Assertions.assertThat;

class UnifiedMigrationTests {
    @Test void memberDatabaseUpgradesToAiSchemaWithoutLosingMembers() throws Exception {
        Path folder = Files.createDirectories(Path.of("build/test-db").toAbsolutePath());
        String url = "jdbc:sqlite:" + folder.resolve("upgrade-" + UUID.randomUUID() + ".db");
        Flyway.configure().dataSource(url, null, null).target("3").load().migrate();
        try (var connection = DriverManager.getConnection(url); var sql = connection.createStatement()) {
            sql.executeUpdate("INSERT INTO users(uid,nickname,provider,terms_version,agreed_at) VALUES('upgrade-user','preserved','email','test','2026-11-04T00:00:00Z')");
        }
        Flyway.configure().dataSource(url, null, null).load().migrate();
        try (var connection = DriverManager.getConnection(url); var sql = connection.createStatement()) {
            try (var result = sql.executeQuery("SELECT nickname,consent_location,consent_notification FROM users WHERE uid='upgrade-user'")) {
                assertThat(result.next()).isTrue();
                assertThat(result.getString(1)).isEqualTo("preserved");
                assertThat(result.getInt(2)).isZero();
                assertThat(result.getInt(3)).isZero();
            }
            try (var result = sql.executeQuery("SELECT COUNT(*) FROM ai_question_requests")) {
                assertThat(result.next()).isTrue();
                assertThat(result.getInt(1)).isZero();
            }
        }
    }
}
