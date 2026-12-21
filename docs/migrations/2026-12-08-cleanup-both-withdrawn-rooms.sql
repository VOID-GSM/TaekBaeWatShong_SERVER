-- 이슈 #61 배포 전에 쌓인, 두 참여자가 모두 탈퇴한 채팅방을 한 번 정리한다. 여러 번 실행해도 결과가 같다.
START TRANSACTION;

UPDATE reports r
JOIN chat_rooms c ON c.id = r.chat_room_id
JOIN users l ON l.id = c.participant_low_id
JOIN users h ON h.id = c.participant_high_id
SET r.chat_room_id = NULL
WHERE l.withdrawn_at IS NOT NULL AND h.withdrawn_at IS NOT NULL;

DELETE m FROM chat_messages m
JOIN chat_rooms c ON c.id = m.room_id
JOIN users l ON l.id = c.participant_low_id
JOIN users h ON h.id = c.participant_high_id
WHERE l.withdrawn_at IS NOT NULL AND h.withdrawn_at IS NOT NULL;

DELETE c FROM chat_rooms c
JOIN users l ON l.id = c.participant_low_id
JOIN users h ON h.id = c.participant_high_id
WHERE l.withdrawn_at IS NOT NULL AND h.withdrawn_at IS NOT NULL;

COMMIT;
