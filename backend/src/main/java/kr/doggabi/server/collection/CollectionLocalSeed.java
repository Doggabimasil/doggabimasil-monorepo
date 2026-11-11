package kr.doggabi.server.collection;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.springframework.stereotype.Component;

/**
 * 로컬 실행 전용 첫 출시 이야기 식별자. 검수된 정릉 대본은 jar 리소스에서 읽는다.
 * 의릉·심우장은 완성 해설을 반영하기 전까지 script를 비워 둔다.
 * 운영에는 실행하지 않으며 기존 콘텐츠는 보존한다. 과거 시드의 정확한 임시 문구만 갱신한다.
 */
@Component
@Profile("local")
class CollectionLocalSeed implements ApplicationRunner {

	private static final Logger log = LoggerFactory.getLogger(CollectionLocalSeed.class);

	private static final String[][] STORIES = {
			{"JEONGNEUNG-01", "JEONGNEUNG", "도성 밖으로 옮겨진 능"},
			{"UIREUNG-01", "UIREUNG", "위아래로 놓인 두 봉분"},
			{"SIMWOOJANG-01", "SIMWOOJANG", "북쪽을 향한 집"},
	};

	private final JdbcTemplate jdbc;

	CollectionLocalSeed(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	public void run(ApplicationArguments args) {
		// 파일을 먼저 읽어 검수 대본이 없으면 DB를 일부만 바꾸지 않고 실패한다.
		String jeongneung = reviewedJeongneungScript();
		int inserted = 0;
		int migrated = 0;
		for (String[] s : STORIES) {
			String script = s[0].equals("JEONGNEUNG-01") ? jeongneung : "";
			inserted += jdbc.update("""
					INSERT OR IGNORE INTO stories (story_id, site_id, seq, title, script)
					VALUES (?, ?, ?, ?, ?)""",
					s[0], s[1], CollectionRepository.FIRST_RELEASE_SEQ, s[2], script);
			migrated += jdbc.update("""
					UPDATE stories SET script = ?
					WHERE story_id = ? AND site_id = ? AND seq = ? AND title = ?
					AND script = '대본 준비 중 (로컬 임시)'""",
					script, s[0], s[1], CollectionRepository.FIRST_RELEASE_SEQ, s[2]);
		}
		if (inserted > 0 || migrated > 0) {
			log.info("로컬 이야기 메타데이터 {}개 추가, 이전 임시 대본 {}개 갱신", inserted, migrated);
		}
	}

	private static String reviewedJeongneungScript() {
		try (var input = new ClassPathResource("narration/jeongneung_01.txt").getInputStream()) {
			String script = new String(input.readAllBytes(), StandardCharsets.UTF_8).strip();
			if (script.isBlank()) {
				throw new IllegalStateException("검수된 정릉 대본이 비어 있습니다.");
			}
			return script;
		} catch (IOException e) {
			throw new IllegalStateException("검수된 정릉 대본 리소스를 읽을 수 없습니다.", e);
		}
	}
}
