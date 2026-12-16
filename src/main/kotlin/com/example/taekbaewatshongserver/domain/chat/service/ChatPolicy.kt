package com.example.taekbaewatshongserver.domain.chat.service

import com.example.taekbaewatshongserver.domain.chat.entity.ChatRoom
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
 * - 택배기사(ADMIN + DRIVER)·키오스크(ADMIN + KIOSK)와 유형이 정해지지 않은 관리자는 아무와도 채팅할 수 없다
 * - 그 밖의 조합(관리자끼리, 학생끼리, 선생님끼리)은 모두 불가
 * - 예외: 학생 ↔ 학생회 학생(COUNCIL) 방은 챗봇 연계로만 만들어지며, 두 사람이 모두 학생인 동안만 따로 판단한다([canAccessRoom], [requireCanSend])
 * - 차단 가능 여부는 [isBlockable]에서 따로 판단한다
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

    /** 챗봇 연계로 학생 ↔ 학생회 학생 방을 만들 수 있는지 판단한다. 채팅 상대 검색·직접 방 생성에는 쓰지 않는다. */
    fun resolveCouncilRoomType(student: User, council: User): ChatRoomType {
        if (student.id != null && student.id == council.id) {
            throw ChatException.SelfChat()
        }
        if (council.isWithdrawn) {
            throw ChatException.PartnerWithdrawn()
        }
        if (student.role != Role.STUDENT || !council.isStudentCouncil) {
            throw ChatException.NotAllowed("학생회 상담은 학생과 학생회 학생 사이에서만 가능합니다.")
        }
        return ChatRoomType.COUNCIL
    }

    /**
     * 이미 있는 방을 볼 수 있는지 판단한다. 목록·조회·메시지 조회·읽음 처리·안 읽은 수에 쓴다.
     *
     * 학생끼리인 학생회 방은 학생회 플래그를 보지 않는다. 활동이 끝나도 두 학생 모두 기록을 계속 본다.
     * 한쪽이 학생이 아니게 되면 방 종류와 관계없이 일반 쌍 규칙을 쓴다.
     */
    fun canAccessRoom(user: User, room: ChatRoom): Boolean {
        val partner = room.partnerOf(user)
        return room.appliesCouncilRules || canAccessRoomWith(user, partner)
    }

    /** 이 방에 지금 메시지를 보낼 수 있는지 확인한다. 안 되면 [ChatException]을 던진다. */
    fun requireCanSend(user: User, room: ChatRoom) {
        val partner = room.partnerOf(user)
        if (!room.appliesCouncilRules) {
            resolveRoomType(user, partner)
            return
        }
        if (partner.isWithdrawn) {
            throw ChatException.PartnerWithdrawn()
        }
        if (!user.isStudentCouncil && !partner.isStudentCouncil) {
            throw ChatException.NotAllowed("학생회 활동이 끝난 상대와의 상담방이라 더는 메시지를 보낼 수 없습니다. 챗봇에서 다시 연결해주세요.")
        }
    }

    /**
     * [target]을 차단할 수 있는지 판단한다. 관리자(ADMIN)가 낀 조합은 택배·분실 신고 연락이 끊기지 않도록 차단할 수 없다.
     *
     * - 학생 ↔ 선생님 채팅 상대(CLIENT)
     * - 학생 ↔ 학생: 학생회 규칙이 적용되는 학생회 상담방([sharedRoom])을 함께 쓰거나, 둘 중 한 명이 지금 학생회일 때.
     *   차단하면 그 방에서 서로 메시지를 보낼 수 없고, 이후 학생회 연계에서도 서로 담당자로 고르지 않는다.
     *
     * [sharedRoom]은 두 사람 사이의 방이다(없으면 null).
     */
    fun isBlockable(user: User, target: User, sharedRoom: ChatRoom?): Boolean {
        if ((user.id != null && user.id == target.id) || target.isWithdrawn) {
            return false
        }
        if (user.role == Role.STUDENT && target.role == Role.STUDENT) {
            return sharedRoom?.appliesCouncilRules == true || user.isStudentCouncil || target.isStudentCouncil
        }
        return try {
            resolveRoomType(user, target) == ChatRoomType.CLIENT
        } catch (e: ChatException) {
            false
        }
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
        return ChatRoomType.STAFF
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
