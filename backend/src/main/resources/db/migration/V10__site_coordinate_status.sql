-- 공개 좌표의 검수 상태는 현장 재생 판정 설정과 분리한다. 기존 임시 좌표를 검증 완료로 승격하지 않는다.
ALTER TABLE sites ADD COLUMN coordinate_status TEXT NOT NULL DEFAULT 'PROVISIONAL'
    CHECK (coordinate_status IN ('PROVISIONAL', 'VERIFIED'));
