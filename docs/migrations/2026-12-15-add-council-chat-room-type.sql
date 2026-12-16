-- 채팅방 종류에 COUNCIL(학생 ↔ 학생회 학생) 추가 (챗봇 상담 연계)
--
-- chat_rooms.type은 Hibernate가 MySQL 네이티브 ENUM으로 만든 컬럼이고, ddl-auto: update는 ENUM 값을 늘리지 않는다.
-- 이 스크립트를 돌리지 않으면 학생회 연결이 "Data truncated for column 'type'"로 항상 500이 난다.
-- CI는 매번 새 DB를 만들어 COUNCIL이 처음부터 들어가므로 이 문제가 드러나지 않는다.
--
-- develop·main에 머지하면 바로 자동 배포되므로, 반드시 머지하기 전에 각 DB(개발·운영)에서 실행한다.
-- 이전 서버 코드는 늘어난 ENUM에서도 그대로 동작한다.
--
-- 운영 DB는 2026-12-10-chat-room-type-driver-to-staff.sql을 먼저 COMMIT까지 끝낸 뒤, 같은 서비스 중지 구간에서 실행한다.
-- 운영의 옛 코드(main)는 STAFF를 읽지 못하므로, 서버가 도는 중에 변환하면 채팅이 500이 된다. 전체 순서는 그 파일 상단에 있다.
--
-- 1 → 2 → 3 → 4 순서로 실행하고(운영은 3을 건너뛴다), 1·2 결과를 확인한 뒤에만 다음으로 넘어간다.

-- 1. 현재 컬럼 정의. enum('STAFF','CLIENT')이어야 한다.
--    운영은 위 파일을 실행한 뒤라 DRIVER도 남아 있을 수 있다. 2에서 DRIVER가 0건이면 그대로 4를 실행한다.
--    이미 COUNCIL이 있으면 끝난 것이다. ENUM이 아니거나 NULL을 허용하면 4를 그대로 쓰지 말고 정의부터 확인한다.
SHOW COLUMNS FROM chat_rooms LIKE 'type';

-- 2. 실제로 저장된 값. STAFF·CLIENT만 있어야 한다.
SELECT type, COUNT(*) AS cnt FROM chat_rooms GROUP BY type;

-- 3. [주의] 운영에서는 실행하지 않는다. DRIVER가 남아 있으면 2026-12-10-chat-room-type-driver-to-staff.sql로 돌아가 변환한다.
--    개발 DB에서는 1의 정의나 2의 결과에 DRIVER가 있을 때만 실행한다. 4보다 먼저 정리해야 한다.
--    DRIVER는 STAFF의 예전 이름이다(7f68881). 남은 채로 4를 실행하면 실패하거나,
--    strict 모드가 아닌 DB에서는 값이 빈 문자열로 바뀌어 그 방을 읽을 수 없게 된다.
--    택배기사와 연결된 방도 STAFF가 되지만, 서버가 상대의 관리자 유형을 보고 숨기므로 보이지 않는다.
--    실행한 뒤 2를 다시 실행해 DRIVER가 0건인지 확인한다.
-- ALTER TABLE chat_rooms MODIFY COLUMN type ENUM('DRIVER','STAFF','CLIENT','COUNCIL') NOT NULL;
-- UPDATE chat_rooms SET type = 'STAFF' WHERE type = 'DRIVER';

-- 4. COUNCIL 추가
ALTER TABLE chat_rooms MODIFY COLUMN type ENUM('STAFF','CLIENT','COUNCIL') NOT NULL;

-- enum('STAFF','CLIENT','COUNCIL')이어야 한다
SHOW COLUMNS FROM chat_rooms LIKE 'type';
