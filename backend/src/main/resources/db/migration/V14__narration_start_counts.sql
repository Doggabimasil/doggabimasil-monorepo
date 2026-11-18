-- 해설 시작 기록을 회원과 떼어 장소·이야기·날짜(KST)별 횟수로만 남긴다.
-- 해설은 기기에서 현장을 확인한 뒤에만 시작되므로 visits(uid·장소·시각)는 개인위치정보가 된다.
-- 기존 기록은 합계로 옮긴 뒤 visits 테이블을 지운다.
CREATE TABLE narration_start_counts (
    site_id  TEXT    NOT NULL REFERENCES sites(site_id),
    story_id TEXT    NOT NULL REFERENCES stories(story_id),
    day      TEXT    NOT NULL,
    starts   INTEGER NOT NULL CHECK (starts > 0),
    PRIMARY KEY (site_id, story_id, day)
);

INSERT INTO narration_start_counts(site_id, story_id, day, starts)
SELECT site_id, story_id, date(started_at, '+9 hours'), COUNT(*)
FROM visits WHERE story_id IS NOT NULL
GROUP BY site_id, story_id, date(started_at, '+9 hours');

DROP TABLE visits;
