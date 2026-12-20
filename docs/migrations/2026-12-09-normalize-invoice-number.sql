-- 운송장 번호 정규화 (PR #68, #87, #91)
--
-- 서버는 이제 운송장 번호의 공백, 대시 문자(-, –, －, − 등), 보이지 않는 서식 문자(제로폭 공백, BOM 등)를
-- 지운 값으로 저장·조회한다.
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
--    서버의 Parcel.stripInvoiceNumber(Char.isWhitespace() || 대시 || 서식 문자)와 같은 문자를 지운다.
--    - CHAR(9~13): 탭, 줄 바꿈, VT, FF, CR
--    - CHAR(28~31): FS/GS/RS/US. 바코드 GS1 구분자(U+001D)가 여기 들어간다. ICU \s는 이것을 지우지 않는다.
--    - [:Z:]: 모든 공백 구분자(Zs, Zl, Zp). 줄 바꿈 없는 공백(U+00A0, U+2007, U+202F)도 포함한다.
--    - [:Pd:]: 대시 문장 부호. U+2212(−)는 수학 기호라 따로 넣는다.
--    - [:Cf:]: 보이지 않는 서식 문자. 제로폭 공백(U+200B), BOM(U+FEFF), soft hyphen(U+00AD), word joiner(U+2060) 등.
--      서버도 보조 평면 Cf(U+E0001 등)까지 코드 포인트 단위로 지운다.
--      utf8mb4_0900_ai_ci는 이 문자들을 비교에서 무시하므로 = 비교로는 이미 같은 행이 찾아질 수 있지만,
--      저장된 값에는 남아 택배사 조회 등에 그대로 쓰이므로 지운다.
--      MySQL에 번들된 ICU의 유니코드 버전이 서버 JDK보다 낮으면, 최근에 Cf로 추가된 일부 문자(U+0890, U+0891,
--      U+13439~U+1343F 등)는 서버만 지운다. 운송장 번호에 나올 문자가 아니라 무시해도 된다.
--    ICU [:space:]는 서버가 지우지 않는 U+0085(NEL)까지 지우고, ICU \s는 VT(U+000B)와 U+001C~U+001F를
--    빠뜨려서 위 조합을 쓴다.
--    sql_mode의 NO_BACKSLASH_ESCAPES 여부와 관계없이 같게 동작하도록 백슬래시를 쓰지 않는다.
--    비 ASCII 문자는 CHAR(<UTF-8 바이트열> USING utf8mb4)로 만든다. CHAR()는 255 이하 인자를 1바이트로 내보내므로
--    USING utf16에 0x00A0 같은 값을 주면 2바이트가 되지 못해 잘못된 문자열(strict 모드에서 NULL)이 된다.
--    CHAR(9~13, 28~31)은 1바이트 ASCII 제어 문자라 utf8mb4로 그대로 올바르다.
--    - 0xE28892: U+2212 (−, 마이너스 기호)
SET @invoice_strip = CONCAT(
    '[',
    CHAR(9, 10, 11, 12, 13, 28, 29, 30, 31 USING utf8mb4),
    CHAR(0xE28892 USING utf8mb4),
    '[:Z:][:Pd:][:Cf:]]'
) COLLATE utf8mb4_bin;

-- 패턴 확인. 모두 'AB'여야 한다 (GS 구분자, NBSP, 전각 하이픈, 마이너스 기호, 제로폭 공백, BOM, soft hyphen, 보조 평면 서식 문자).
-- NULL이 나오면 패턴이나 확인용 문자가 잘못 만들어진 것이니 1~3을 실행하지 않는다.
--    - 0xC2A0: U+00A0 (NBSP), 0xEFBC8D: U+FF0D (－, 전각 하이픈), 0xE28892: U+2212 (−)
--    - 0xE2808B: U+200B (제로폭 공백), 0xEFBBBF: U+FEFF (BOM), 0xC2AD: U+00AD (soft hyphen), 0xF3A08081: U+E0001 (language tag)
SELECT REGEXP_REPLACE(CONCAT('A', CHAR(29 USING utf8mb4), 'B'), @invoice_strip, '') AS gs,
       REGEXP_REPLACE(CONCAT('A', CHAR(0xC2A0 USING utf8mb4), 'B'), @invoice_strip, '') AS nbsp,
       REGEXP_REPLACE(CONCAT('A', CHAR(0xEFBC8D USING utf8mb4), 'B'), @invoice_strip, '') AS fullwidth_hyphen,
       REGEXP_REPLACE(CONCAT('A', CHAR(0xE28892 USING utf8mb4), 'B'), @invoice_strip, '') AS minus_sign,
       REGEXP_REPLACE(CONCAT('A', CHAR(0xE2808B USING utf8mb4), 'B'), @invoice_strip, '') AS zero_width_space,
       REGEXP_REPLACE(CONCAT('A', CHAR(0xEFBBBF USING utf8mb4), 'B'), @invoice_strip, '') AS bom,
       REGEXP_REPLACE(CONCAT('A', CHAR(0xC2AD USING utf8mb4), 'B'), @invoice_strip, '') AS soft_hyphen,
       REGEXP_REPLACE(CONCAT('A', CHAR(0xF3A08081 USING utf8mb4), 'B'), @invoice_strip, '') AS language_tag;
-- 확인용 문자 자체가 올바른지도 본다. 순서대로 1, 1, 1, 1, 1, 1, 1, 1과 C2A0, EFBC8D, E28892, E2808B, EFBBBF, C2AD, F3A08081이어야 한다.
SELECT CHAR_LENGTH(CHAR(0xC2A0 USING utf8mb4)) AS nbsp_len,
       CHAR_LENGTH(CHAR(0xEFBC8D USING utf8mb4)) AS fullwidth_hyphen_len,
       CHAR_LENGTH(CHAR(0xE28892 USING utf8mb4)) AS minus_sign_len,
       CHAR_LENGTH(CHAR(29 USING utf8mb4)) AS gs_len,
       CHAR_LENGTH(CHAR(0xE2808B USING utf8mb4)) AS zero_width_space_len,
       CHAR_LENGTH(CHAR(0xEFBBBF USING utf8mb4)) AS bom_len,
       CHAR_LENGTH(CHAR(0xC2AD USING utf8mb4)) AS soft_hyphen_len,
       CHAR_LENGTH(CHAR(0xF3A08081 USING utf8mb4)) AS language_tag_len,
       HEX(CHAR(0xC2A0 USING utf8mb4)), HEX(CHAR(0xEFBC8D USING utf8mb4)), HEX(CHAR(0xE28892 USING utf8mb4)),
       HEX(CHAR(0xE2808B USING utf8mb4)), HEX(CHAR(0xEFBBBF USING utf8mb4)), HEX(CHAR(0xC2AD USING utf8mb4)),
       HEX(CHAR(0xF3A08081 USING utf8mb4));

-- 1. 정리 대상 행
SELECT id, invoice_number,
       REGEXP_REPLACE(invoice_number, @invoice_strip, '') AS normalized
FROM parcels
WHERE invoice_number REGEXP @invoice_strip;

-- 2. 서버가 건너뛰는 행
--    유니크 인덱스와 같은 기준으로 묶도록 COLLATE utf8mb4_0900_ai_ci를 명시해 대소문자·악센트를 무시한다.
--    (패턴이 utf8mb4_bin이라 REGEXP_REPLACE 결과의 콜레이션에 기대지 않는다. 열 콜레이션이 다르면
--     information_schema.COLUMNS의 COLLATION_NAME으로 바꿔 쓴다.)
--    서버도 같은 기준(InvoiceNumberBackfillPlan.comparisonKey)으로 겹침을 판단하므로 'ab-1'과 'AB 1',
--    'ab-1'과 이미 저장된 'AB1'은 여기서 한 묶음으로 나오고 서버는 모두 건너뛴다.
--    cnt > 1: 같은 택배가 형태만 다르게 두 번 이상 등록된 경우다. 주인·상태·분실 신고(reports.parcel_id)를
--    확인해 남길 행을 정하고 나머지를 먼저 정리한다.
--    normalized = '': 공백·대시·서식 문자만 들어 있던 행이다. 실제 운송장 번호를 확인해 고치거나 정리한다.
SELECT REGEXP_REPLACE(invoice_number, @invoice_strip, '') COLLATE utf8mb4_0900_ai_ci AS normalized,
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
    SELECT REGEXP_REPLACE(invoice_number, @invoice_strip, '') COLLATE utf8mb4_0900_ai_ci AS normalized
    FROM parcels
    GROUP BY normalized
    HAVING COUNT(*) = 1
) unique_value ON unique_value.normalized = REGEXP_REPLACE(p.invoice_number, @invoice_strip, '') COLLATE utf8mb4_0900_ai_ci
SET p.invoice_number = REGEXP_REPLACE(p.invoice_number, @invoice_strip, '')
WHERE p.invoice_number REGEXP @invoice_strip
  AND unique_value.normalized <> '';

-- 2의 parcel_ids 중 공백·대시가 남은 행 수와 같아야 한다.
-- 2의 cnt는 이미 정규화된 행(충돌 상대)까지 세므로 cnt 합계와는 다를 수 있다.
SELECT COUNT(*) AS remaining FROM parcels WHERE invoice_number REGEXP @invoice_strip;

COMMIT;
