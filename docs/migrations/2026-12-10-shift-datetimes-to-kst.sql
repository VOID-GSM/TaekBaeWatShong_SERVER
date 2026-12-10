-- 저장된 시각을 KST로 보정 (이슈 #70)
--
-- 서버는 이제 JVM 기본 시간대를 Asia/Seoul로 고정해 시각을 만든다(LocalDateTime.now()).
-- 그 전에 저장된 행은 배포 서버 OS 시간대 기준의 벽시계 시각이라, 보정하지 않으면
--   - 채팅·알림·택배 시각이 계속 어긋나게 표시되고
--   - 새 행(KST)과 옛 행이 섞여 방치 판정(arrived_at 기준 24시간), 3일 보관 필터,
--     refresh token·초대 코드 만료 비교가 그 차이만큼 틀어진다.
--
-- ※ 서버가 원래 KST였다면 보정할 것이 없다. 0단계 결과가 +09:00이면 이 스크립트를 실행하지 않는다.
-- ※ 한 번만 실행한다. 두 번 실행하면 그만큼 다시 밀린다. 실행 전에 #70에 실행 기록(5단계)이 있는지 확인한다.
--
-- 적용 시점 (서버·DB마다 따로 한 번씩)
--   - 개발: 이 변경을 develop에 머지하기 직전. 머지하면 개발 서버에만 배포된다.
--   - 운영: develop → main 릴리스 PR을 머지하기 직전. 운영 서버와 운영 DB에서 아래 순서를 다시 진행하고,
--     3단계의 "PR 머지"는 릴리스 PR 머지로 읽는다. 개발에서 실행했다고 운영을 건너뛰지 않는다.
--
-- 실행 순서
--   0. 옛 시간대 확인 (아래)
--   1. 채팅을 하나 보내 두고 보낸 시각(KST)을 적어 둔 뒤, 앱 서버에서 서비스 중지:
--      systemctl --user stop taekbaewatshong
--      (중지하지 않으면 실행 중에 옛 시간대로 쓰인 행이 섞인다)
--      이어서 옛 jar를 다른 이름으로 옮겨 CI 자동 롤백을 막는다:
--      mv /home/ubuntu/taekbaewatshong/app.jar /home/ubuntu/taekbaewatshong/app.jar.before-kst
--      (CI는 새 버전이 120초 안에 뜨지 않으면 배포 직전의 app.jar로 자동 롤백한다. 롤백용 app.jar.prev는
--       배포할 때 그 시점의 app.jar를 복사해 새로 만들므로 app.jar.prev를 지워서는 막을 수 없고,
--       app.jar가 없어야 "롤백할 직전 jar가 없습니다"로 멈춘다)
--   2. 이 스크립트의 1~3 실행. 3의 결과가 1에서 적어 둔 시각과 같을 때만 직접 COMMIT;
--      (COMMIT은 주석으로 막혀 있어서, 커밋하지 않고 연결을 닫으면 롤백된다)
--   3. PR을 머지해 새 버전을 배포 (CI가 서비스를 다시 띄운다)
--      배포가 실패해도 옛 jar(app.jar.before-kst)를 다시 띄우지 않는다. 보정한 데이터 위에 옛 시간대 행이 쌓여 구분할 수 없게 된다.
--      수정 배포를 기다리거나, 옛 jar를 띄워야 하면 먼저 보정을 되돌린다:
--      2단계의 각 UPDATE를 CONVERT_TZ(컬럼, '+09:00', @old_tz)로 바꿔 실행한다.
--      고정 오프셋이면 정확히 원래 값으로 돌아간다. 서머타임 이름이면 서머타임이 끝날 때 겹치는 1시간은 구분되지 않는다.
--   4. 채팅을 하나 보내 chat_messages.created_at이 실제 KST 시각과 같은지 확인. 확인되면 app.jar.before-kst를 지운다.
--   5. 이슈 #70에 실행 기록을 남긴다: 개발/운영 구분, 실행 시각, @old_tz 값, 실행 직전 chat_messages의 MAX(id)
--      다시 실행했는지 데이터만으로는 알 수 없으므로, 실행 전에 이 기록부터 확인한다.
--
-- 대상이 아닌 컬럼: reports.lost_estimated_at
--   사용자가 앱에서 입력한 값을 그대로 저장하므로 이미 KST다.

-- 0. 옛 시간대 확인
--   앱 서버에서 `date +%Z%z` 또는 `timedatectl`로 OS 시간대를 확인하고,
--   최근 채팅 하나의 created_at과 실제 보낸 시각(KST)의 차이로 교차 확인한다.
--   DB_URL에 connectionTimeZone·serverTimezone 옵션이 있으면 저장값이 OS 시간대와 다를 수 있으니,
--   이 경우 데이터로 확인한 차이를 따른다.
--
--   @old_tz에는 '+00:00' 같은 고정 오프셋 또는 'America/New_York' 같은 이름을 넣는다.
--   서머타임이 있는 시간대(미국 등)였다면 이름을 써야 날짜별 오프셋 차이(1시간)까지 맞게 보정된다.
--   이름을 쓰려면 MySQL 시간대 테이블이 로드돼 있어야 하며, 아래 확인 쿼리가 NULL이면 로드되지 않은 것이다.
SET @old_tz = '+00:00';

-- 1. 변환 확인 (NULL이 나오면 이후를 실행하지 않는다. 파일을 통째로 실행했다면 COMMIT하지 않고 연결을 닫는다)
SELECT CONVERT_TZ('2026-12-01 00:00:00', @old_tz, '+09:00') AS converted;

SELECT id, created_at, CONVERT_TZ(created_at, @old_tz, '+09:00') AS converted
FROM chat_messages
ORDER BY id DESC
LIMIT 5;

-- 2. 보정
START TRANSACTION;

UPDATE admin_invite_codes
SET expires_at = CONVERT_TZ(expires_at, @old_tz, '+09:00'),
    created_at = CONVERT_TZ(created_at, @old_tz, '+09:00');

UPDATE admin_invite_code_usages
SET used_at = CONVERT_TZ(used_at, @old_tz, '+09:00');

UPDATE refresh_tokens
SET expires_at = CONVERT_TZ(expires_at, @old_tz, '+09:00'),
    revoked_at = CONVERT_TZ(revoked_at, @old_tz, '+09:00'),
    created_at = CONVERT_TZ(created_at, @old_tz, '+09:00');

UPDATE chat_blocks
SET created_at = CONVERT_TZ(created_at, @old_tz, '+09:00');

UPDATE chat_messages
SET created_at = CONVERT_TZ(created_at, @old_tz, '+09:00'),
    hidden_at = CONVERT_TZ(hidden_at, @old_tz, '+09:00');

UPDATE chat_message_reports
SET processed_at = CONVERT_TZ(processed_at, @old_tz, '+09:00'),
    created_at = CONVERT_TZ(created_at, @old_tz, '+09:00');

UPDATE chat_rooms
SET last_message_at = CONVERT_TZ(last_message_at, @old_tz, '+09:00'),
    created_at = CONVERT_TZ(created_at, @old_tz, '+09:00');

UPDATE drivers
SET created_at = CONVERT_TZ(created_at, @old_tz, '+09:00');

UPDATE driver_scan_logs
SET scanned_at = CONVERT_TZ(scanned_at, @old_tz, '+09:00');

UPDATE device_tokens
SET created_at = CONVERT_TZ(created_at, @old_tz, '+09:00');

UPDATE notifications
SET created_at = CONVERT_TZ(created_at, @old_tz, '+09:00');

UPDATE notification_settings
SET updated_at = CONVERT_TZ(updated_at, @old_tz, '+09:00');

UPDATE parcels
SET arrived_at = CONVERT_TZ(arrived_at, @old_tz, '+09:00'),
    claimed_at = CONVERT_TZ(claimed_at, @old_tz, '+09:00'),
    created_at = CONVERT_TZ(created_at, @old_tz, '+09:00');

UPDATE reports
SET created_at = CONVERT_TZ(created_at, @old_tz, '+09:00'),
    updated_at = CONVERT_TZ(updated_at, @old_tz, '+09:00');

UPDATE users
SET withdrawn_at = CONVERT_TZ(withdrawn_at, @old_tz, '+09:00');

-- 3. 확인 후 커밋
--    마지막으로 보낸 채팅의 실제 KST 시각과 같은지 본다. 같으면 직접 COMMIT; 다르면 ROLLBACK;
--    파일을 통째로 실행해도 자동으로 커밋되지 않도록 COMMIT은 주석으로 둔다.
SELECT id, created_at
FROM chat_messages
ORDER BY id DESC
LIMIT 5;

-- COMMIT;
