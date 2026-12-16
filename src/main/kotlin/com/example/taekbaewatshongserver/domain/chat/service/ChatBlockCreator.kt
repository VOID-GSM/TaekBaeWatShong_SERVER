package com.example.taekbaewatshongserver.domain.chat.service

import com.example.taekbaewatshongserver.domain.chat.entity.ChatBlock
import com.example.taekbaewatshongserver.domain.chat.repository.ChatBlockRepository
import com.example.taekbaewatshongserver.domain.user.entity.User
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional

/**
 * 차단 행 저장만 별도 트랜잭션으로 분리한다.
 *
 * 같은 차단을 동시에 요청해 유니크 제약에 걸리면 이 트랜잭션만 롤백되고, 호출한 쪽은 이미 저장된 차단을 다시 조회할 수 있다.
 */
@Component
class ChatBlockCreator(
    private val chatBlockRepository: ChatBlockRepository,
) {
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    fun create(blocker: User, blocked: User): ChatBlock = chatBlockRepository.saveAndFlush(ChatBlock(blocker = blocker, blocked = blocked))
}
