-- 로그인 제공자에 APPLE 추가 (관리자 전용 Sign in with Apple)
--
-- users.provider는 Hibernate가 MySQL 네이티브 ENUM으로 만든 컬럼이고, ddl-auto: update는 ENUM 값을 늘리지 않는다.
-- 이 스크립트를 돌리지 않으면 Apple로 관리자를 새로 등록할 때 "Data truncated for column 'provider'"로 실패한다.
-- CI는 매번 새 DB를 만들어 APPLE이 처음부터 들어가므로 이 문제가 드러나지 않는다.
--
-- develop·main에 머지하면 바로 자동 배포되므로, 머지하기 전에 각 DB(개발·운영)에서 실행한다.
-- 이전 서버 코드는 늘어난 ENUM에서도 그대로 동작한다.

-- 1. 현재 컬럼 정의. enum('GOOGLE','DATAGSM','LOCAL')이고 Null이 YES이어야 한다.
--    이미 APPLE이 있으면 끝난 것이다. 정의가 다르면 2를 그대로 쓰지 말고 값 목록과 NULL 허용 여부부터 맞춘다.
SHOW COLUMNS FROM users LIKE 'provider';

-- 2. APPLE 추가
ALTER TABLE users MODIFY COLUMN provider ENUM('GOOGLE','DATAGSM','APPLE','LOCAL') NULL;

-- enum('GOOGLE','DATAGSM','APPLE','LOCAL')이어야 한다
SHOW COLUMNS FROM users LIKE 'provider';
