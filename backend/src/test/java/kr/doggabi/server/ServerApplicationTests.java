package kr.doggabi.server;

import kr.doggabi.server.auth.TokenVerifier;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class ServerApplicationTests {

	// 개발·배포 DB를 건드리지 않도록 실행마다 build/test-db/ 아래 새 DB를 쓴다.
	// (@TempDir는 Windows에서 컨텍스트가 연 DB 파일을 지우지 못해 실패하므로 쓰지 않는다.)
	@DynamicPropertySource
	static void dbPath(DynamicPropertyRegistry registry) throws IOException {
		Path dir = Files.createDirectories(Path.of("build", "test-db").toAbsolutePath());
		Path dbFile = dir.resolve(UUID.randomUUID() + ".db");
		registry.add("doggabi.db.path", dbFile::toString);
	}

	// 테스트에서는 Firebase 서비스 계정 키 없이 실행한다.
	@MockitoBean
	TokenVerifier tokenVerifier;

	@Autowired
	JdbcTemplate jdbc;

	@Test
	void contextLoads() {
	}

	@Test
	void migrationsCreateSchemaAndSeedSites() {
		Integer siteCount = jdbc.queryForObject("SELECT COUNT(*) FROM sites", Integer.class);
		Integer foreignKeys = jdbc.queryForObject("PRAGMA foreign_keys", Integer.class);

		assertThat(siteCount).isEqualTo(3);
		assertThat(foreignKeys).isEqualTo(1);
	}

	@Test
	void chatSummaryUpdatedAtChangesOnUpdate() {
		jdbc.update("INSERT INTO users (uid, nickname, provider, terms_version, agreed_at) VALUES ('u1', 'n', 'email', 'v1', '2026-11-01T00:00:00Z')");
		jdbc.update("INSERT INTO stories (story_id, site_id, seq, title, script) VALUES ('s1', 'JEONGNEUNG', 1, 't', 'sc')");
		jdbc.update("INSERT INTO chat_summaries (uid, story_id, summary, updated_at) VALUES ('u1', 's1', 'old', '2000-01-01T00:00:00Z')");

		jdbc.update("""
				INSERT INTO chat_summaries (uid, story_id, summary) VALUES ('u1', 's1', 'new')
				ON CONFLICT (uid, story_id) DO UPDATE SET summary = excluded.summary""");

		String updatedAt = jdbc.queryForObject("SELECT updated_at FROM chat_summaries WHERE uid = 'u1'", String.class);
		assertThat(updatedAt).isNotEqualTo("2000-01-01T00:00:00Z");
	}
}
