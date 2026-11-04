-- 가입 선택 동의 2개 (D06): 위치기반서비스 이용약관 · 새 이야기 알림. 거부해도 가입 가능하므로 기본값 0.
-- 필수 3개(만 14세 이상 · 서비스 이용약관 · 개인정보 수집·이용)는 동의해야만 회원 행이 생기므로
-- 기존 age_confirmed · terms_version · agreed_at 으로 기록한다.
ALTER TABLE users ADD COLUMN consent_location INTEGER NOT NULL DEFAULT 0 CHECK (consent_location IN (0, 1));
ALTER TABLE users ADD COLUMN consent_notification INTEGER NOT NULL DEFAULT 0 CHECK (consent_notification IN (0, 1));
