-- 운송장 번호 정규화 (PR #68, #87)
--
-- 서버는 이제 운송장 번호의 공백과 대시 문자(-, –, －, − 등)를 지운 값으로 저장·조회한다.
-- 그 전에 저장된 행은 원래 형태로 남아 있으면 도착 처리(/parcel/complete)·수령(/parcel/claim)·
-- 분실 신고에서 404가 나고, 같은 택배를 정규화된 번호로 한 번 더 등록할 수 있다.
--
-- #87부터 서버가 시작할 때마다 이 정리를 자동으로 한다 (InvoiceNumberBackfill).
-- 정규화하면 빈 값이 되는 행과, 다른 행과 번호가 같아지는 행은 건너뛰고
-- "[운송장 정규화] ... 건너뜀" WARN 로그에 parcel id를 남긴다.
-- 이 스크립트는 그렇게 남은 행을 사람이 확인·정리할 때만 쓴다. 배포 절차에서 따로 돌릴 필요는 없다.
--
-- MySQL 8.0 이상 (REGEXP_REPLACE, ICU 정규식) 필요.
-- 0 → 1 → 2 → 3 순서로 같은 세션에서 실행하고, 0·1·2 결과를 확인한 뒤에만 3을 실행한다.

-- 0. 지울 문자 패턴
--    서버의 Parcel.stripInvoiceNumber(Char.isWhitespace() || 대시)와 같은 문자를 지운다.
--    - CHAR(9~13): 탭, 줄 바꿈, VT, FF, CR
--    - CHAR(28~31): FS/GS/RS/US. 바코드 GS1 구분자(U+001D)가 여기 들어간다. ICU \s는 이것을 지우지 않는다.
--    - [:Z:]: 모든 공백 구분자(Zs, Zl, Zp). 줄 바꿈 없는 공백(U+00A0, U+2007, U+202F)도 포함한다.
--    - [:Pd:]: 대시 문장 부호. U+2212(−)는 수학 기호라 따로 넣는다.
--    ICU [:space:]는 서버가 지우지 않는 U+0085(NEL)까지 지우고, ICU \s는 VT(U+000B)와 U+001C~U+001F를
--    빠뜨려서 위 조합을 쓴다.
--    sql_mode의 NO_BACKSLASH_ESCAPES 여부와 관계없이 같게 동작하도록 백슬래시를 쓰지 않는다.
SET @invoice_strip = CONCAT(
    '[',
    CHAR(9, 10, 11, 12, 13, 28, 29, 30, 31 USING utf8mb4),
    CONVERT(CHAR(0x2212 USING utf16) USING utf8mb4),
    '[:Z:][:Pd:]]'
) COLLATE utf8mb4_bin;

-- 패턴 확인. 모두 'AB'여야 한다 (GS 구분자, NBSP, 전각 하이픈, 마이너스 기호).
SELECT REGEXP_REPLACE(CONCAT('A', CHAR(29 USING utf8mb4), 'B'), @invoice_strip, '') AS gs,
       REGEXP_REPLACE(CONCAT('A', CONVERT(CHAR(0x00A0 USING utf16) USING utf8mb4), 'B'), @invoice_strip, '') AS nbsp,
       REGEXP_REPLACE(CONCAT('A', CONVERT(CHAR(0xFF0D USING utf16) USING utf8mb4), 'B'), @invoice_strip, '') AS fullwidth_hyphen,
       REGEXP_REPLACE(CONCAT('A', CONVERT(CHAR(0x2212 USING utf16) USING utf8mb4), 'B'), @invoice_strip, '') AS minus_sign;

-- 1. 정리 대상 행
SELECT id, invoice_number,
       REGEXP_REPLACE(invoice_number, @invoice_strip, '') AS normalized
FROM parcels
WHERE invoice_number REGEXP @invoice_strip;

-- 2. 서버가 건너뛰는 행
--    cnt > 1: 같은 택배가 형태만 다르게 두 번 이상 등록된 경우다. 주인·상태·분실 신고(reports.parcel_id)를
--    확인해 남길 행을 정하고 나머지를 먼저 정리한다.
--    normalized = '': 공백·대시만 들어 있던 행이다. 실제 운송장 번호를 확인해 고치거나 정리한다.
SELECT REGEXP_REPLACE(invoice_number, @invoice_strip, '') AS normalized,
       COUNT(*) AS cnt,
       GROUP_CONCAT(id ORDER BY id) AS parcel_ids
FROM parcels
GROUP BY normalized
HAVING cnt > 1 OR normalized = '';

-- 3. 정리
--    2에서 걸리는 행(빈 값, 다른 행과 겹치는 값)은 건드리지 않는다. 서버의 자동 정리와 같은 기준이다.
START TRANSACTION;

UPDATE parcels p
JOIN (
    SELECT REGEXP_REPLACE(invoice_number, @invoice_strip, '') AS normalized
    FROM parcels
    GROUP BY normalized
    HAVING COUNT(*) = 1
) unique_value ON unique_value.normalized = REGEXP_REPLACE(p.invoice_number, @invoice_strip, '')
SET p.invoice_number = unique_value.normalized
WHERE p.invoice_number REGEXP @invoice_strip
  AND unique_value.normalized <> '';

-- 2의 parcel_ids 중 공백·대시가 남은 행 수와 같아야 한다.
-- 2의 cnt는 이미 정규화된 행(충돌 상대)까지 세므로 cnt 합계와는 다를 수 있다.
SELECT COUNT(*) AS remaining FROM parcels WHERE invoice_number REGEXP @invoice_strip;

COMMIT;
