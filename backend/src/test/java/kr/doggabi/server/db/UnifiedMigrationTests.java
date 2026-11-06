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

    @Test void populatedAiV4DatabasePreservesRequestsRetriesUsageAndCascadesAfterV5() throws Exception {
        Path folder=Files.createDirectories(Path.of("build/test-db").toAbsolutePath());
        String url="jdbc:sqlite:"+folder.resolve("principal-upgrade-"+UUID.randomUUID()+".db")+"?foreign_keys=on";
        Flyway.configure().dataSource(url,null,null).target("4").load().migrate();
        try(var connection=DriverManager.getConnection(url);var sql=connection.createStatement()) {
            sql.executeUpdate("INSERT INTO users(uid,nickname,provider,terms_version,agreed_at,age_confirmed,status) VALUES('owner','name','email','test','2026-11-06T00:00:00Z',1,'active')");
            sql.executeUpdate("INSERT INTO stories(story_id,site_id,seq,title,script) VALUES('story','JEONGNEUNG',1,'test','test')");
            for(String id:new String[]{"first","retry"}) sql.executeUpdate("INSERT INTO ai_question_requests(request_id,uid,client_request_id,fingerprint,context_id,chat_session_id,site_id,story_id,state,charge_state,quota_day,created_at,deadline_at,expires_at,retry_of_request_id) VALUES('"+id+"','owner','"+id+"','fp','context','session','JEONGNEUNG','story','FAILED','NOT_CHARGED','2026-11-06','2026-11-06T00:00:00Z','2026-11-06T00:00:15Z','2026-11-07T00:00:00Z',"+(id.equals("retry")?"'first'":"NULL")+")");
            sql.executeUpdate("INSERT INTO ai_question_daily_usage VALUES('owner','2026-11-06',2,1)");
            sql.executeUpdate("INSERT INTO ai_generation_attempts(request_id,budget_month,started_at,generation_calls) VALUES('first','2026-11','2026-11-06T00:00:00Z',1)");
        }
        Flyway.configure().dataSource(url,null,null).load().migrate();
        try(var connection=DriverManager.getConnection(url);var sql=connection.createStatement()) {
            try(var r=sql.executeQuery("SELECT COUNT(*) FROM ai_question_requests")){assertThat(r.next()).isTrue();assertThat(r.getInt(1)).isEqualTo(2);}
            try(var r=sql.executeQuery("SELECT retry_of_request_id FROM ai_question_requests WHERE request_id='retry'")){assertThat(r.next()).isTrue();assertThat(r.getString(1)).isEqualTo("first");}
            try(var r=sql.executeQuery("SELECT charged,reserved FROM ai_question_daily_usage")){assertThat(r.next()).isTrue();assertThat(r.getInt(1)).isEqualTo(2);assertThat(r.getInt(2)).isEqualTo(1);}
            try(var r=sql.executeQuery("SELECT generation_calls FROM ai_generation_attempts")){assertThat(r.next()).isTrue();assertThat(r.getInt(1)).isEqualTo(1);}
            try(var r=sql.executeQuery("PRAGMA foreign_key_check")){assertThat(r.next()).isFalse();}
            sql.executeUpdate("DELETE FROM users WHERE uid='owner'");
            try(var r=sql.executeQuery("SELECT COUNT(*) FROM ai_question_requests")){assertThat(r.next()).isTrue();assertThat(r.getInt(1)).isZero();}
        }
    }
}
