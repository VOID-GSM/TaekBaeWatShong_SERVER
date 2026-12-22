-- 알림 종류에 REPORT_CREATED(새 분실 신고 접수, 학생생활안전부 관리자에게) 추가 (이슈 #84)
--
-- notifications.type은 Hibernate가 MySQL 네이티브 ENUM으로 만들었을 수 있고, ddl-auto: update는 ENUM 값을 늘리지 않는다.
-- ENUM인데 이 스크립트를 돌리지 않으면 분실 신고는 접수되지만, 학생생활안전부 관리자에게 가는 알림과 푸시가
-- "Data truncated for column 'type'"로 저장되지 않는다(비동기 처리라 API 응답에는 드러나지 않고 로그에만 남는다).
-- CI는 매번 새 DB를 만들어 REPORT_CREATED가 처음부터 들어가므로 이 문제가 드러나지 않는다.
--
-- develop·main에 머지하면 바로 자동 배포되므로, 머지하기 전에 각 DB(개발·운영)에서 실행한다.
-- 2026-12-16-add-delegated-notification-type.sql, 2026-12-16-add-report-progress-notification-type.sql을
-- 아직 실행하지 않은 DB라면 그것부터 차례로 실행한다.
-- 이전 서버 코드는 늘어난 ENUM에서도 그대로 동작한다. 다만 REPORT_CREATED 알림이 저장된 뒤 이전 코드로 되돌리면
-- 그 알림을 받은 관리자의 알림 목록이 500이 되므로, 되돌리기 전에 REPORT_CREATED 알림을 먼저 지운다.
--   DELETE FROM notifications WHERE type = 'REPORT_CREATED';

-- 1. 현재 컬럼 정의. enum에 아래 일곱 값이 있고 Null이 NO이어야 한다.
--    varchar이거나 이미 REPORT_CREATED가 있으면 끝난 것이다.
--    값 목록이나 순서가 다르면 2를 그대로 쓰지 말고, 나온 값을 순서 그대로 쓰고 맨 뒤에 REPORT_CREATED를 붙인다.
SHOW COLUMNS FROM notifications LIKE 'type';

-- 2. REPORT_CREATED 추가
ALTER TABLE notifications
    MODIFY COLUMN type ENUM('REGISTERED','ARRIVED','ZONE_ASSIGNED','CLAIMED','UNCLAIMED_REMINDER','DELEGATED','REPORT_PROGRESS_CHANGED','REPORT_CREATED') NOT NULL;

-- 맨 뒤에 REPORT_CREATED가 있어야 한다
SHOW COLUMNS FROM notifications LIKE 'type';
