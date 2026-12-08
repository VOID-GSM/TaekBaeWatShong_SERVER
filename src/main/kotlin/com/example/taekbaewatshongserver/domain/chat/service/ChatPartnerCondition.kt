package com.example.taekbaewatshongserver.domain.chat.service

import com.example.taekbaewatshongserver.domain.user.entity.AuthProvider
import com.example.taekbaewatshongserver.domain.user.entity.Role
import com.example.taekbaewatshongserver.domain.user.entity.User

/**
 * 채팅 상대 후보 조건.
 *
 * 관리자(ADMIN) 후보는 역할과 상관없이 언제나 학생생활안전부(STAFF) 관리자만 해당한다.
 *
 * @property roles 로그인 수단과 무관하게 채팅할 수 있는 역할
 * @property dataGsmOnlyRole DataGSM 계정으로 로그인한 경우에만 채팅할 수 있는 역할 (없으면 null)
 */
data class ChatPartnerCondition(
    val roles: Set<Role>,
    val dataGsmOnlyRole: Role? = null,
) {
    val isEmpty: Boolean
        get() = roles.isEmpty() && dataGsmOnlyRole == null

    fun matches(candidate: User): Boolean {
        if (candidate.role == Role.ADMIN && !candidate.isStaffAdmin) {
            return false
        }
        return candidate.role in roles ||
            (candidate.role == dataGsmOnlyRole && candidate.provider == AuthProvider.DATAGSM)
    }

    companion object {
        /** 채팅할 수 있는 상대가 없다. 택배기사·유형 미지정 관리자에게 쓴다. */
        val NONE = ChatPartnerCondition(roles = emptySet())
    }
}
