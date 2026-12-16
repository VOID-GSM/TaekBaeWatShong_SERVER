-- 관리자 유형에 KIOSK(택배함 키오스크 기기 계정) 추가 (이슈 #73)
--
-- users.admin_type과 admin_invite_codes.admin_type은 Hibernate가 MySQL 네이티브 ENUM으로 만들었을 수 있고,
-- ddl-auto: update는 ENUM 값을 늘리지 않는다.
-- ENUM인데 이 스크립트를 돌리지 않으면 KIOSK 초대 코드 발급과 KIOSK 관리자 등록이 "Data truncated for column 'admin_type'"로 실패한다.
-- 기존 관리자와 나머지 API에는 영향이 없다.
-- CI는 매번 새 DB를 만들어 KIOSK가 처음부터 들어가므로 이 문제가 드러나지 않는다.
--
-- develop·main에 머지하면 바로 자동 배포되므로, 머지하기 전에 각 DB(개발·운영)에서 실행한다.
-- 이전 서버 코드는 늘어난 ENUM에서도 그대로 동작한다. 다만 KIOSK 값이 저장된 뒤에는 이전 코드로 되돌리면
-- 그 행을 읽을 때 500이 나므로, 되돌리기 전에 KIOSK 계정과 초대 코드를 먼저 정리한다.
--
-- 운영 DB에 admin_type 컬럼이 아직 없으면 2026-12-10-chat-room-type-driver-to-staff.sql을 먼저 실행한다.

-- 1. 현재 컬럼 정의. 둘 다 enum('DRIVER','STAFF')이고 Null이 YES이어야 한다.
--    varchar이거나 이미 KIOSK가 있으면 그 테이블은 끝난 것이다.
--    정의가 다르면 2를 그대로 쓰지 말고 값 목록과 순서, NULL 허용 여부부터 맞춘다.
--    admin_invite_codes에 admin_type 컬럼이나 테이블이 아직 없으면 새 버전이 KIOSK까지 넣어 만들므로 그 테이블은 건너뛴다.
SHOW COLUMNS FROM users LIKE 'admin_type';
SHOW COLUMNS FROM admin_invite_codes LIKE 'admin_type';

-- 2. KIOSK 추가
ALTER TABLE users MODIFY COLUMN admin_type ENUM('DRIVER','STAFF','KIOSK') NULL;
ALTER TABLE admin_invite_codes MODIFY COLUMN admin_type ENUM('DRIVER','STAFF','KIOSK') NULL;

-- 둘 다 enum('DRIVER','STAFF','KIOSK')이어야 한다
SHOW COLUMNS FROM users LIKE 'admin_type';
SHOW COLUMNS FROM admin_invite_codes LIKE 'admin_type';

-- 3. (선택, 새 버전 배포 후) 이미 STAFF로 등록해 쓰던 키오스크 계정을 KIOSK로 바꾼다.
--    이미 관리자인 계정은 KIOSK 초대 코드를 넣고 로그인해도 유형이 바뀌지 않으므로 직접 바꿔야 한다.
--    배포 전에 실행하면 이전 코드가 KIOSK를 읽지 못해 그 계정의 요청이 500이 된다.
-- UPDATE users SET admin_type = 'KIOSK' WHERE email = '<키오스크 계정 이메일>' AND role = 'ADMIN';
