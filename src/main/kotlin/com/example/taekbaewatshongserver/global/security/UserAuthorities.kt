package com.example.taekbaewatshongserver.global.security

import com.example.taekbaewatshongserver.domain.user.entity.User
import org.springframework.security.core.GrantedAuthority
import org.springframework.security.core.authority.SimpleGrantedAuthority

/**
 * 사용자에게 주는 권한 목록. JWT 필터와 OAuth2 principal이 같은 정의를 쓰게 한다.
 *
 * - `ROLE_<role>`: `hasRole('ADMIN')` 등으로 검사한다. 키오스크 계정에는 주지 않는다.
 * - [STAFF_ADMIN]: 학생생활안전부 관리자(ADMIN + STAFF)에게만 준다. `hasAuthority('ADMIN_STAFF')`로 검사한다.
 *   VOID 팀 계정([AdminBootstrap.isVoidTeam])도 STAFF지만 학생생활안전부가 아니므로 주지 않는다.
 *   `ROLE_ADMIN`은 그대로라 초대 코드 발급은 계속 되고, 채팅·챗봇 연결은 이 권한이 아니라 엔티티 값으로 판단하므로 영향이 없다.
 * - [KIOSK_ADMIN]: 키오스크 계정(ADMIN + KIOSK)이 받는 유일한 권한. `hasAuthority('ADMIN_KIOSK')`로 검사한다.
 *   기기에 저장되는 계정이라 유출에 대비해 `ROLE_ADMIN`을 빼서, `hasRole('ADMIN')` API가 새로 생겨도 자동으로 막히게 한다.
 */
object UserAuthorities {

    const val STAFF_ADMIN = "ADMIN_STAFF"
    const val KIOSK_ADMIN = "ADMIN_KIOSK"

    fun of(user: User, adminBootstrap: AdminBootstrap): List<GrantedAuthority> = buildList {
        if (user.isKiosk) {
            add(SimpleGrantedAuthority(KIOSK_ADMIN))
            return@buildList
        }
        add(SimpleGrantedAuthority("ROLE_${user.role}"))
        if (user.isStaffAdmin && !adminBootstrap.isVoidTeam(user)) {
            add(SimpleGrantedAuthority(STAFF_ADMIN))
        }
    }
}
