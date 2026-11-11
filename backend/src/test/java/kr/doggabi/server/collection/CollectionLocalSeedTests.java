package kr.doggabi.server.collection;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import static org.assertj.core.api.Assertions.assertThat;

class CollectionLocalSeedTests {

	@Test
	void seedsReviewedScriptAndMigratesOnlyExactOwnedPlaceholders() throws Exception {
		try (var source = new SingleConnectionDataSource("jdbc:sqlite::memory:", true)) {
			var jdbc = new JdbcTemplate(source);
			jdbc.execute("""
					CREATE TABLE stories(story_id TEXT PRIMARY KEY,site_id TEXT,seq INTEGER,
					title TEXT,script TEXT,UNIQUE(site_id,seq))""");
			var seed = new CollectionLocalSeed(jdbc);
			seed.run(null);
			String reviewed = jdbc.queryForObject("SELECT script FROM stories WHERE story_id='JEONGNEUNG-01'", String.class);
			assertThat(reviewed).isNotBlank().doesNotContain("로컬 임시");
			assertThat(jdbc.queryForList("SELECT script FROM stories WHERE story_id<>'JEONGNEUNG-01'", String.class))
					.containsExactly("", "");
			jdbc.update("UPDATE stories SET script='대본 준비 중 (로컬 임시)' WHERE story_id='JEONGNEUNG-01'");
			jdbc.update("UPDATE stories SET script='직접 작성한 의릉 대본' WHERE story_id='UIREUNG-01'");
			seed.run(null);
			seed.run(null);
			assertThat(jdbc.queryForObject("SELECT count(*) FROM stories", Integer.class)).isEqualTo(3);
			assertThat(jdbc.queryForObject("SELECT script FROM stories WHERE story_id='JEONGNEUNG-01'", String.class)).isEqualTo(reviewed);
			assertThat(jdbc.queryForObject("SELECT script FROM stories WHERE story_id='UIREUNG-01'", String.class)).isEqualTo("직접 작성한 의릉 대본");
		}
	}

	@Test
	void preservesConflictingIdentitiesAndUserTitles() throws Exception {
		try (var source = new SingleConnectionDataSource("jdbc:sqlite::memory:", true)) {
			var jdbc = new JdbcTemplate(source);
			jdbc.execute("CREATE TABLE stories(story_id TEXT PRIMARY KEY,site_id TEXT,seq INTEGER,title TEXT,script TEXT,UNIQUE(site_id,seq))");
			jdbc.update("INSERT INTO stories VALUES('JEONGNEUNG-01','UIREUNG',2,'다른 제목','대본 준비 중 (로컬 임시)')");
			jdbc.update("INSERT INTO stories VALUES('owned-story','JEONGNEUNG',1,'직접 작성한 제목','직접 작성한 대본')");
			var before = jdbc.queryForList("SELECT * FROM stories ORDER BY story_id");
			new CollectionLocalSeed(jdbc).run(null);
			assertThat(jdbc.queryForList("SELECT * FROM stories WHERE story_id IN ('JEONGNEUNG-01','owned-story') ORDER BY story_id")).isEqualTo(before);
		}
	}
}
