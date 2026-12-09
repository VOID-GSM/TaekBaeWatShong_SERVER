-- 운송장 번호 정규화 (PR #68)
--
-- 서버는 이제 운송장 번호의 공백과 대시 문자(-, –, －, − 등)를 지운 값으로 저장·조회한다.
-- 그 전에 저장된 행은 원래 형태로 남아 있어서, 이 스크립트를 돌리기 전까지는
-- 도착 처리(/parcel/complete)·수령(/parcel/claim)·분실 신고에서 404가 나고
-- 같은 택배를 정규화된 번호로 한 번 더 등록할 수 있다. 서버 배포 직후에 실행한다.
--
-- MySQL 8.0 이상 (REGEXP_REPLACE, ICU 정규식) 필요.
-- 1 → 2 → 3 순서로 실행하고, 1·2 결과를 확인한 뒤에만 3을 실행한다.

-- 1. 정리 대상 행
SELECT id, invoice_number,
       REGEXP_REPLACE(invoice_number, '[\\s\\p{Pd}−]', '') AS normalized
FROM parcels
WHERE invoice_number REGEXP '[\\s\\p{Pd}−]';

-- 2. 정리하면 충돌하는 행 (결과가 있으면 3을 실행하지 말 것)
--    같은 택배가 형태만 다르게 두 번 등록된 경우다. 유니크 제약 때문에 3이 실패하므로,
--    주인·상태·분실 신고(reports.parcel_id)를 확인해 남길 행을 정하고 나머지를 먼저 정리한다.
--    normalized가 빈 문자열인 행도 여기서 확인해 직접 처리한다.
SELECT REGEXP_REPLACE(invoice_number, '[\\s\\p{Pd}−]', '') AS normalized,
       COUNT(*) AS cnt,
       GROUP_CONCAT(id ORDER BY id) AS parcel_ids
FROM parcels
GROUP BY normalized
HAVING cnt > 1 OR normalized = '';

-- 3. 정리
START TRANSACTION;

UPDATE parcels
SET invoice_number = REGEXP_REPLACE(invoice_number, '[\\s\\p{Pd}−]', '')
WHERE invoice_number REGEXP '[\\s\\p{Pd}−]';

-- 0건이어야 한다
SELECT COUNT(*) AS remaining FROM parcels WHERE invoice_number REGEXP '[\\s\\p{Pd}−]';

COMMIT;
