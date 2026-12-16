-- 알림 종류에 DELEGATED(대리 수령인으로 지정됨) 추가 (이슈 #73)
--
-- notifications.type은 Hibernate가 MySQL 네이티브 ENUM으로 만들었을 수 있고, ddl-auto: update는 ENUM 값을 늘리지 않는다.
-- ENUM인데 이 스크립트를 돌리지 않으면 대리 수령인 지정은 되지만, 지정된 사람에게 가는 알림이
-- "Data truncated for column 'type'"로 저장되지 않는다(비동기 처리라 API 응답에는 드러나지 않고 로그에만 남는다).
-- CI는 매번 새 DB를 만들어 DELEGATED가 처음부터 들어가므로 이 문제가 드러나지 않는다.
--
-- develop·main에 머지하면 바로 자동 배포되므로, 머지하기 전에 각 DB(개발·운영)에서 실행한다.
-- 이전 서버 코드는 늘어난 ENUM에서도 그대로 동작한다. 다만 DELEGATED 알림이 저장된 뒤 이전 코드로 되돌리면
-- 그 알림을 받은 사람의 알림 목록이 500이 되므로, 되돌리기 전에 DELEGATED 알림을 먼저 지운다.

-- 1. 현재 컬럼 정의. enum에 아래 다섯 값이 있고 Null이 NO이어야 한다.
--    varchar이거나 이미 DELEGATED가 있으면 끝난 것이다.
--    값 목록이나 순서가 다르면 2를 그대로 쓰지 말고, 나온 값을 순서 그대로 쓰고 맨 뒤에 DELEGATED를 붙인다.
SHOW COLUMNS FROM notifications LIKE 'type';

-- 2. DELEGATED 추가
ALTER TABLE notifications
    MODIFY COLUMN type ENUM('REGISTERED','ARRIVED','ZONE_ASSIGNED','CLAIMED','UNCLAIMED_REMINDER','DELEGATED') NOT NULL;

-- 맨 뒤에 DELEGATED가 있어야 한다
SHOW COLUMNS FROM notifications LIKE 'type';
