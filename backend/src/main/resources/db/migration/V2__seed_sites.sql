-- 초기 유적지 데이터 (좌표는 임시값 — 현장 답사 후 이 파일이 아닌 새 마이그레이션의 UPDATE로 교체)
-- site_id는 기능명세서 v0.10(RAG 설계 값), 인물은 common.md 유적지·인물 표 기준
INSERT INTO sites (site_id, name, lat, lng, category, open_hours, persona) VALUES
  ('JEONGNEUNG', '정릉',   37.6026, 127.0104, '조선왕릉',       NULL, '신덕왕후'),
  ('UIREUNG',    '의릉',   37.6118, 127.0571, '조선왕릉',       NULL, '경종'),
  ('SIMWOOJANG', '심우장', 37.5935, 127.0035, '근대 문화유산', NULL, '한용운');
