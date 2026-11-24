-- 영어·중국어 답변 신고: 화면에 보인 옮긴 글(answer_text)과 함께 검증한 한국어 원문 답과 답한 언어를 남긴다.
-- 운영자가 원문으로 읽고, 한국어 답이 틀렸는지 옮기다 틀렸는지 가릴 수 있게 한다. 한국어 답은 두 칸 모두 비워 둔다.
ALTER TABLE reports ADD COLUMN answer_language TEXT;
ALTER TABLE reports ADD COLUMN source_answer_text TEXT;
