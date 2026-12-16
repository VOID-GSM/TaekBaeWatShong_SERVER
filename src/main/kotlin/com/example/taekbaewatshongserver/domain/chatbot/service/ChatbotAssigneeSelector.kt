package com.example.taekbaewatshongserver.domain.chatbot.service

import com.example.taekbaewatshongserver.domain.chat.entity.ChatRoom
import com.example.taekbaewatshongserver.domain.chat.entity.ChatRoomType
import com.example.taekbaewatshongserver.domain.chat.repository.ChatRoomRepository
import com.example.taekbaewatshongserver.domain.chat.service.ChatBlockService
import com.example.taekbaewatshongserver.domain.chatbot.entity.ChatbotHandoffTarget
import com.example.taekbaewatshongserver.domain.chatbot.repository.ChatbotSessionRepository
import com.example.taekbaewatshongserver.domain.user.entity.AdminType
import com.example.taekbaewatshongserver.domain.user.entity.Role
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.domain.user.repository.UserRepository
import com.example.taekbaewatshongserver.global.exception.ChatbotException
import com.example.taekbaewatshongserver.global.security.AdminBootstrap
import org.springframework.stereotype.Component
import java.time.LocalDateTime

/**
 * 챗봇 연계 담당자 선택.
 *
 * 1. 이 학생과 이미 같은 종류의 방이 있는 후보가 있으면 그 사람을 고른다(가장 최근 대화한 방, 같으면 id 오름차순).
 *    같은 쌍의 방은 하나뿐이라 새 방이 생기지 않고, 학생 사정을 이미 아는 담당자에게 이어 준다. 부하가 몰릴 수 있지만 허용한다.
 * 2. 없으면 최근 [ChatbotProperties.Handoff.balanceWindowDays]일 동안 연계를 가장 적게 받은 후보, 같으면 id 오름차순.
 *
 * 잠금을 쓰지 않으므로 동시 연계 두 건이 같은 사람을 고를 수 있다. 균등 분배는 최선 노력이다.
 * 호출자(ChatbotHandoffService) 트랜잭션 안에서 쓴다.
 */
@Component
class ChatbotAssigneeSelector(
    private val userRepository: UserRepository,
    private val chatRoomRepository: ChatRoomRepository,
    private val chatbotSessionRepository: ChatbotSessionRepository,
    private val chatBlockService: ChatBlockService,
    private val adminBootstrap: AdminBootstrap,
    private val properties: ChatbotProperties,
) {

    fun select(student: User, target: ChatbotHandoffTarget, now: LocalDateTime = LocalDateTime.now()): User {
        val candidates = availableAssignees(student, target)
        if (candidates.isEmpty()) {
            throw ChatbotException.NoAssignee("지금 연결할 수 있는 ${target.description} 담당자가 없습니다. 다른 연결 대상을 선택해주세요.")
        }

        existingRoomPartner(student, candidates, roomTypeOf(target))?.let { return it }

        val since = now.minusDays(properties.handoff.balanceWindowDays)
        val counts = chatbotSessionRepository.countHandoffsByAssignee(candidates.map { requireNotNull(it.id) }, since)
            .associate { it.assigneeId to it.handoffCount }

        return candidates.minWith(compareBy<User> { counts[it.id] ?: 0L }.thenBy { requireNotNull(it.id) })
    }

    /** 이 학생이 연결할 수 있는 담당자(id 오름차순). 본인과 차단 관계인 사람은 뺀다. */
    fun availableAssignees(student: User, target: ChatbotHandoffTarget): List<User> {
        val blockedIds = chatBlockService.statesOf(student).keys
        return candidatesOf(student, target).filterNot { it.id in blockedIds }
    }

    /** 학생이 직접 고른 담당자. 목록을 본 뒤 탈퇴·차단 등으로 후보에서 빠졌거나 후보가 아닌 ID면 NoAssignee다. */
    fun choose(student: User, target: ChatbotHandoffTarget, assigneeId: Long): User = availableAssignees(student, target).find { it.id == assigneeId }
        ?: throw ChatbotException.NoAssignee("선택한 ${target.description} 담당자에게 지금 연결할 수 없습니다. 다른 담당자를 선택해주세요.")

    private fun candidatesOf(student: User, target: ChatbotHandoffTarget): List<User> = when (target) {
        ChatbotHandoffTarget.STUDENT_AFFAIRS -> staffAdmins().filterNot(::isVoidTeam)
        ChatbotHandoffTarget.VOID_TEAM -> staffAdmins().filter(::isVoidTeam)
        ChatbotHandoffTarget.STUDENT_COUNCIL ->
            userRepository.findAllByRoleAndStudentCouncilTrueAndWithdrawnAtIsNullOrderByIdAsc(Role.STUDENT)
                .filter { it.id != student.id }
    }

    private fun staffAdmins(): List<User> = userRepository.findAllByRoleAndAdminTypeAndWithdrawnAtIsNullOrderByIdAsc(Role.ADMIN, AdminType.STAFF)

    // 팀 계정도 STAFF 관리자라 유형만으로는 학생부 선생님과 구분되지 않는다. 부트스트랩 이메일로 구분한다.
    // 운영 규칙: STAFF 관리자 초대 코드는 학생생활안전부 선생님에게만 주고, VOID 계정은 부트스트랩 계정 하나다.
    // 그래서 "부트스트랩이 아닌 STAFF = 학생부"로 본다. STAFF 코드를 다른 사람에게도 주게 되면
    // 이메일로 추론하지 말고 계정마다 연계 그룹을 저장해야 한다.
    private fun isVoidTeam(admin: User): Boolean = adminBootstrap.isBootstrapEmail(admin.email)

    private fun existingRoomPartner(student: User, candidates: List<User>, type: ChatRoomType): User? {
        val candidatesById = candidates.associateBy { requireNotNull(it.id) }
        return chatRoomRepository.findAllByParticipant(student)
            .filter { it.type == type }
            .mapNotNull { room -> candidatesById[room.partnerOf(student).id]?.let { partner -> RoomPartner(room, partner) } }
            .sortedWith(
                compareByDescending<RoomPartner> { it.room.lastMessageAt ?: it.room.createdAt }
                    .thenBy { requireNotNull(it.partner.id) },
            )
            .firstOrNull()
            ?.partner
    }

    private data class RoomPartner(val room: ChatRoom, val partner: User)

    companion object {
        fun roomTypeOf(target: ChatbotHandoffTarget): ChatRoomType = when (target) {
            ChatbotHandoffTarget.STUDENT_AFFAIRS, ChatbotHandoffTarget.VOID_TEAM -> ChatRoomType.STAFF
            ChatbotHandoffTarget.STUDENT_COUNCIL -> ChatRoomType.COUNCIL
        }
    }
}
