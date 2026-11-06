package kr.doggabi.server.collection;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 로컬 실행(bootRun = local 프로필) 전용 임시 이야기 3개. 도감 저장(collection.story_id)이 stories를 참조하므로
 * 해설 콘텐츠가 들어오기 전에도 앱에서 도감을 시험할 수 있게 한다.
 * <p>
 * 운영·테스트 DB에는 넣지 않는다 (이야기 콘텐츠는 해설 담당의 콘텐츠 반영 경로로 들어온다).
 * 같은 story_id나 같은 장소의 seq 1 이야기가 이미 있으면 건드리지 않는다.
 * story_id는 앱 StoryContent의 'JEONGNEUNG-01'과 같은 형식, 제목은 Figma 기준 임시값이다.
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
		int inserted = 0;
		for (String[] s : STORIES) {
			inserted += jdbc.update("""
					INSERT OR IGNORE INTO stories (story_id, site_id, seq, title, script)
					VALUES (?, ?, ?, ?, '대본 준비 중 (로컬 임시)')""",
					s[0], s[1], CollectionRepository.FIRST_RELEASE_SEQ, s[2]);
		}
		if (inserted > 0) {
			log.info("로컬 도감 시험용 임시 이야기 {}개를 넣었어요.", inserted);
		}
	}
}
