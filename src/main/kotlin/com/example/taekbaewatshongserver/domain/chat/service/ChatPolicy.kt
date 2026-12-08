package com.example.taekbaewatshongserver.domain.chat.service

import com.example.taekbaewatshongserver.domain.chat.entity.ChatRoomType
import com.example.taekbaewatshongserver.domain.user.entity.AuthProvider
import com.example.taekbaewatshongserver.domain.user.entity.Role
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.global.exception.ChatException

/**
 * 1:1 채팅 상대 허용 규칙.
 *
 * - 학생생활안전부 관리자(ADMIN + STAFF) ↔ 학생/선생님: 항상 허용
 * - 학생 ↔ 선생님: 양쪽 모두 DataGSM 계정으로 로그인한 경우에만 허용
 * - 택배기사(ADMIN + DRIVER)와 유형이 정해지지 않은 관리자는 아무와도 채팅할 수 없다
 * - 그 밖의 조합(관리자끼리, 학생끼리, 선생님끼리)은 모두 불가
 */
object ChatPolicy {

    private val CLIENT_ROLES = setOf(Role.STUDENT, Role.TEACHER)

    fun resolveRoomType(user: User, partner: User): ChatRoomType {
        if (user.id != null && user.id == partner.id) {
            throw ChatException.SelfChat()
        }
        if (partner.isWithdrawn) {
            throw ChatException.PartnerWithdrawn()
        }
        return resolvePairType(user, partner)
    }

    fun isAllowed(user: User, partner: User): Boolean = try {
        resolveRoomType(user, partner)
        true
    } catch (e: ChatException) {
        false
    }

    /**
     * 이미 있는 방을 계속 볼 수 있는지 판단한다. 상대의 탈퇴 여부는 보지 않는다.
     *
     * 관리자 유형을 구분하기 전에 택배기사와 연결된 문의 방처럼, 지금 규칙으로는 만들 수 없는 방을 숨기는 데 쓴다.
     */
    fun canAccessRoomWith(user: User, partner: User): Boolean = try {
        resolvePairType(user, partner)
        true
    } catch (e: ChatException) {
        false
    }

    /** [isAllowed]와 같은 규칙을 채팅 상대 조회 쿼리 조건으로 표현한다. */
    fun partnerCondition(user: User): ChatPartnerCondition = when (user.role) {
        Role.ADMIN -> if (user.isStaffAdmin) ChatPartnerCondition(roles = CLIENT_ROLES) else ChatPartnerCondition.NONE
        Role.STUDENT -> clientPartnerCondition(user, Role.TEACHER)
        Role.TEACHER -> clientPartnerCondition(user, Role.STUDENT)
    }

    private fun resolvePairType(user: User, partner: User): ChatRoomType {
        val userIsClient = user.role in CLIENT_ROLES
        val partnerIsClient = partner.role in CLIENT_ROLES

        return when {
            user.role == Role.ADMIN && partnerIsClient -> requireStaffAdmin(user)
            userIsClient && partner.role == Role.ADMIN -> requireStaffAdmin(partner)
            userIsClient && partnerIsClient -> resolveClientRoomType(user, partner)
            else -> throw ChatException.NotAllowed()
        }
    }

    private fun requireStaffAdmin(admin: User): ChatRoomType {
        if (!admin.isStaffAdmin) {
            throw ChatException.NotAllowed("학생·선생님과의 1:1 채팅은 학생생활안전부 관리자만 할 수 있습니다.")
        }
        return ChatRoomType.DRIVER
    }

    private fun clientPartnerCondition(user: User, counterpartRole: Role): ChatPartnerCondition = ChatPartnerCondition(
        roles = setOf(Role.ADMIN),
        dataGsmOnlyRole = counterpartRole.takeIf { user.provider == AuthProvider.DATAGSM },
    )

    private fun resolveClientRoomType(user: User, partner: User): ChatRoomType {
        if (user.provider != AuthProvider.DATAGSM || partner.provider != AuthProvider.DATAGSM) {
            throw ChatException.NotAllowed("학생·선생님 간 1:1 채팅은 양쪽 모두 DataGSM 계정으로 로그인해야 가능합니다.")
        }
        if (user.role == partner.role) {
            throw ChatException.NotAllowed("학생·선생님 간 1:1 채팅은 학생과 선생님 사이에서만 가능합니다.")
        }
        return ChatRoomType.CLIENT
    }
}
