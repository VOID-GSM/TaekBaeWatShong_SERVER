-- 채팅방 종류 DRIVER → STAFF 변환 (이슈 #69)
--
-- #66에서 ChatRoomType.DRIVER를 STAFF로 이름만 바꿨고, 저장된 chat_rooms.type = 'DRIVER' 행은 그대로다.
-- 새 코드가 이 행을 읽으면 enum으로 바꾸지 못해 예외가 나서, 그 방에 참여한 사용자의
-- 메시지 전송·채팅방 목록·방 조회·회원 탈퇴가 모두 500이 된다.
--
-- 개발 DB는 2026-12-09에 조치했다(#69 코멘트). 이 파일은 운영 DB용이다.
--
-- 적용 시점: develop → main 릴리스 PR을 머지하기 직전, 서비스를 멈춘 상태에서.
--   - 배포 "직후"에 하면 새 버전이 뜬 뒤 UPDATE까지 DRIVER 방 사용자의 채팅이 실패한다.
--   - 배포 "전"이라도 옛 버전이 돌고 있으면, 옛 코드에는 STAFF가 없어서 변환한 방을 읽지 못한다.
--   - 서비스를 멈춘 사이에 변환하면 어느 쪽 코드도 섞인 값을 읽지 않는다.
--   같은 릴리스에서 #70 시각 보정(2026-12-10-shift-datetimes-to-kst.sql)도 한다면, 같은 중지 구간에서 이 파일보다 먼저 실행한다.
--   #70 파일의 결과를 확인하고 COMMIT 또는 ROLLBACK으로 끝낸 뒤에만 이 파일을 시작한다.
--   #70 파일은 트랜잭션을 연 채로 끝나는데, 이 파일의 CREATE TABLE·ALTER TABLE·START TRANSACTION은 열려 있던 트랜잭션을
--   암묵적으로 커밋한다. 그대로 이어 실행하면 보정이 틀린 것을 나중에 알아도 ROLLBACK할 수 없다.
--
-- 같은 릴리스에서 실행할 다른 SQL과의 순서
--   서비스 중지 → #70 시각 보정(COMMIT 또는 ROLLBACK까지) → 이 파일(COMMIT까지)
--   → 2026-12-15-add-council-chat-room-type.sql의 1·2·4단계 → 릴리스 PR 머지
--   COUNCIL 파일 3단계에도 같은 DRIVER → STAFF 변환이 있지만 백업과 확인 단계가 없으므로, 운영에서는 건너뛰고 이 파일로 변환한다.
--   COUNCIL 파일 4단계의 ALTER도 열린 트랜잭션을 커밋하므로, 반드시 이 파일을 COMMIT한 뒤에 시작한다.
--
-- 실행 순서
--   1. 운영 앱 서버에서 서비스 중지, 옛 jar를 옮겨 CI 자동 롤백 차단
--      systemctl --user stop taekbaewatshong
--      mv /home/ubuntu/taekbaewatshong/app.jar /home/ubuntu/taekbaewatshong/app.jar.before-staff
--      (#70 절차에서 이미 옮겼으면 건너뛴다. 옛 jar가 다시 뜨면 STAFF 행을 읽지 못한다)
--   2. 이 스크립트의 0~3 실행. 3의 결과에 DRIVER가 없을 때만 직접 COMMIT;
--   3. COUNCIL 파일의 1·2·4단계를 실행한다. 1의 정의에 DRIVER가 남아 있어도 2에서 DRIVER가 0건이면 4로 넘어간다.
--   4. 릴리스 PR을 머지해 새 버전을 배포 (CI가 서비스를 다시 띄운다)
--      배포가 실패해도 옛 jar를 다시 띄우지 않는다. 띄워야 하면 먼저 되돌린다:
--      UPDATE chat_rooms SET type = 'DRIVER' WHERE id IN (SELECT id FROM chat_rooms_backup_issue69 WHERE type = 'DRIVER');
--   5. 앱에서 기존 학생생활안전부 채팅방의 메시지 전송·채팅방 목록·실시간 수신을 확인한다.
--      확인되면 백업 테이블과 옛 jar를 지운다:
--      DROP TABLE chat_rooms_backup_issue69;  /  rm /home/ubuntu/taekbaewatshong/app.jar.before-staff
--   6. #69에 실행 시각과 변환한 행 수를 남긴다.
--
-- 변환한 방 중 학생생활안전부가 아닌 관리자(택배기사 등)가 참여한 방은 ChatPolicy.canAccessRoomWith가
-- 목록·안 읽은 수에서 걸러 내므로 따로 정리하지 않아도 된다.

-- 0. 현재 상태 확인
--    type 컬럼 정의(enum인지 varchar인지, 'STAFF'가 들어 있는지)와 값별 행 수를 본다.
SHOW CREATE TABLE chat_rooms;

SELECT type, COUNT(*) AS cnt
FROM chat_rooms
GROUP BY type;

-- 1. 백업
CREATE TABLE chat_rooms_backup_issue69 AS SELECT * FROM chat_rooms;

-- 2. 컬럼에 STAFF 허용 (type이 MySQL enum이고 'STAFF'가 없을 때만)
--    0에서 본 기존 값 목록을 순서 그대로 쓰고 맨 뒤에 'STAFF'를 붙인다. 값을 빼거나 순서를 바꾸지 않는다.
--    NOT NULL 등 나머지 정의도 0의 결과와 같게 쓴다.
--    ALTER는 트랜잭션 밖에서 바로 반영되지만, 값을 추가하기만 하므로 기존 행과 옛 코드에는 영향이 없다.
--    type이 varchar이거나 이미 'STAFF'가 있으면 건너뛴다.
--
--    예) 0의 결과가 enum('DRIVER','CLIENT')라면:
-- ALTER TABLE chat_rooms MODIFY type ENUM('DRIVER', 'CLIENT', 'STAFF') NOT NULL;

-- 3. 변환 후 커밋
--    결과에 DRIVER가 없으면 직접 COMMIT; 있으면 ROLLBACK;
--    파일을 통째로 실행해도 자동으로 커밋되지 않도록 COMMIT은 주석으로 둔다.
START TRANSACTION;

UPDATE chat_rooms
SET type = 'STAFF'
WHERE type = 'DRIVER';

SELECT type, COUNT(*) AS cnt
FROM chat_rooms
GROUP BY type;

-- COMMIT;
