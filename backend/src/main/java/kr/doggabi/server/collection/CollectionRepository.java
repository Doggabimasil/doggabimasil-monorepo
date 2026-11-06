package kr.doggabi.server.collection;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** collection · chat_summaries · stories · sites 조회. 소유권은 항상 uid 조건으로만 판단한다. */
@Repository
public class CollectionRepository {

	/** 첫 출시는 장소당 이야기 1개(seq = 1). 연동 테스트용 이야기(seq 998·999)는 도감에 보이지 않는다. */
	static final int FIRST_RELEASE_SEQ = 1;

	private final JdbcTemplate jdbc;

	public CollectionRepository(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	record SiteStory(String siteId, String siteName, String persona, String storyId, String storyTitle) {
	}

	record Entry(String storyId, String acquiredAt, String summaryUpdatedAt) {
	}

	record Summary(String text, String updatedAt) {
	}

	record Source(String sourceId, String title, String url) {
	}

	/** 도감 칸 = 첫 출시 이야기. 장소 등록 순서(정릉 · 의릉 · 심우장)대로. */
	List<SiteStory> firstReleaseStories() {
		return jdbc.query("""
				SELECT s.site_id, s.name, s.persona, st.story_id, st.title
				FROM sites s
				JOIN stories st ON st.site_id = s.site_id AND st.seq = ?
				ORDER BY s.rowid""",
				(rs, i) -> new SiteStory(rs.getString("site_id"), rs.getString("name"), rs.getString("persona"),
						rs.getString("story_id"), rs.getString("title")),
				FIRST_RELEASE_SEQ);
	}

	Optional<SiteStory> findFirstReleaseStory(String storyId) {
		return jdbc.query("""
				SELECT s.site_id, s.name, s.persona, st.story_id, st.title
				FROM stories st
				JOIN sites s ON s.site_id = st.site_id
				WHERE st.story_id = ? AND st.seq = ?""",
				(rs, i) -> new SiteStory(rs.getString("site_id"), rs.getString("name"), rs.getString("persona"),
						rs.getString("story_id"), rs.getString("title")),
				storyId, FIRST_RELEASE_SEQ).stream().findFirst();
	}

	/** 내 수집 전부 (storyId → 획득일·요약 갱신일). */
	Map<String, Entry> entriesOf(String uid) {
		Map<String, Entry> result = new HashMap<>();
		jdbc.query("""
				SELECT c.story_id, c.acquired_at, cs.updated_at AS summary_updated_at
				FROM collection c
				LEFT JOIN chat_summaries cs ON cs.uid = c.uid AND cs.story_id = c.story_id
				WHERE c.uid = ?""",
				rs -> {
					Entry e = new Entry(rs.getString("story_id"), rs.getString("acquired_at"),
							rs.getString("summary_updated_at"));
					result.put(e.storyId(), e);
				},
				uid);
		return result;
	}

	Optional<String> acquiredAt(String uid, String storyId) {
		return jdbc.queryForList("SELECT acquired_at FROM collection WHERE uid = ? AND story_id = ?",
				String.class, uid, storyId).stream().findFirst();
	}

	/**
	 * 이미 있으면 아무것도 바꾸지 않는다 → 재저장·재전송해도 수집 1개, 획득일은 최초 값 유지 (COLL02).
	 *
	 * @return 새로 만들었으면 true
	 */
	boolean insertIfAbsent(String uid, String storyId) {
		return jdbc.update("""
				INSERT INTO collection (uid, story_id) VALUES (?, ?)
				ON CONFLICT (uid, story_id) DO NOTHING""", uid, storyId) == 1;
	}

	Optional<Summary> summary(String uid, String storyId) {
		return jdbc.query("SELECT summary, updated_at FROM chat_summaries WHERE uid = ? AND story_id = ?",
				(rs, i) -> new Summary(rs.getString("summary"), rs.getString("updated_at")),
				uid, storyId).stream().findFirst();
	}

	/** 요약의 근거 ID(JSON 배열)를 저장 순서대로 풀어 출처 제목·주소를 붙인다. 새 요약은 검증 출처 스냅샷을 사용하고, 기존 요약만 rag_chunks ID 조회로 호환한다. */
	List<Source> summarySources(String uid, String storyId) {
		return jdbc.query("""
				SELECT j.value AS source_id,
                       CASE WHEN json_array_length(cs.sources_json)>0 THEN json_extract(snap.value,'$.title') ELSE r.source_title END AS source_title,
                       CASE WHEN json_array_length(cs.sources_json)>0 THEN json_extract(snap.value,'$.url') ELSE r.source_url END AS source_url
				FROM chat_summaries cs
				JOIN json_each(cs.source_ids) AS j
				LEFT JOIN rag_chunks r ON r.chunk_id = j.value AND r.site_id = (SELECT site_id FROM stories WHERE story_id=cs.story_id)
                LEFT JOIN json_each(cs.sources_json) AS snap ON json_extract(snap.value,'$.sourceId')=j.value
				WHERE cs.uid = ? AND cs.story_id = ?
				ORDER BY j.key""",
				(rs, i) -> new Source(rs.getString("source_id"), rs.getString("source_title"), rs.getString("source_url")),
				uid, storyId);
	}
}
