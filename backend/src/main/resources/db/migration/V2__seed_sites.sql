-- 초기 유적지 데이터 (좌표는 임시값 — 현장 답사 후 이 파일이 아닌 새 마이그레이션의 UPDATE로 교체)
INSERT INTO sites (site_id, name, lat, lng, category, open_hours, persona) VALUES
  ('jeongneung', '정릉',   37.6026, 127.0104, '조선왕릉',       NULL, '신덕왕후'),
  ('uireung',    '의릉',   37.6118, 127.0571, '조선왕릉',       NULL, '경종·선의왕후'),
  ('simujang',   '심우장', 37.5935, 127.0035, '근대 문화유산', NULL, '한용운');
