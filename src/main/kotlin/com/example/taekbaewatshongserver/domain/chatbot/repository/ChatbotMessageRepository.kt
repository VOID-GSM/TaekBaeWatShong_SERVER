package com.example.taekbaewatshongserver.domain.chatbot.repository

import com.example.taekbaewatshongserver.domain.chatbot.entity.ChatbotMessage
import com.example.taekbaewatshongserver.domain.chatbot.entity.ChatbotMessageRole
import com.example.taekbaewatshongserver.domain.chatbot.entity.ChatbotSession
import com.example.taekbaewatshongserver.domain.user.entity.User
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.time.LocalDateTime

interface ChatbotMessageRepository : JpaRepository<ChatbotMessage, Long> {

    fun findAllBySessionOrderByIdAsc(session: ChatbotSession): List<ChatbotMessage>

    // LLM에 보낼 히스토리 후보. 대체 답변은 대화 맥락이 아니므로 뺀다. 최신순이라 호출자가 뒤집어 쓴다.
    fun findTop20BySessionAndFallbackReasonIsNullOrderByIdDesc(session: ChatbotSession): List<ChatbotMessage>

    fun findFirstBySessionAndRoleAndHandoffSummaryIsNotNullOrderByIdDesc(
        session: ChatbotSession,
        role: ChatbotMessageRole,
    ): ChatbotMessage?

    fun findTop3BySessionAndRoleOrderByIdDesc(session: ChatbotSession, role: ChatbotMessageRole): List<ChatbotMessage>

    @Query(
        """
        select count(m) from ChatbotMessage m
        where m.session.user = :user
          and m.role = com.example.taekbaewatshongserver.domain.chatbot.entity.ChatbotMessageRole.ASSISTANT
          and m.llmCalled = true
          and m.createdAt >= :since
        """,
    )
    fun countLlmRepliesSince(@Param("user") user: User, @Param("since") since: LocalDateTime): Long

    @Modifying(flushAutomatically = true)
    @Query("delete from ChatbotMessage m where m.session.id in (select s.id from ChatbotSession s where s.user = :user)")
    fun deleteAllOf(@Param("user") user: User): Int
}
