package com.example.taekbaewatshongserver.global.security

import com.example.taekbaewatshongserver.domain.user.entity.User
import org.springframework.security.core.GrantedAuthority
import org.springframework.security.core.authority.SimpleGrantedAuthority

/**
 * 사용자에게 주는 권한 목록. JWT 필터와 OAuth2 principal이 같은 정의를 쓰게 한다.
 *
 * - `ROLE_<role>`: `hasRole('ADMIN')` 등으로 검사한다.
 * - [STAFF_ADMIN]: 학생생활안전부 관리자(ADMIN + STAFF)에게만 준다. `hasAuthority('ADMIN_STAFF')`로 검사한다.
 */
object UserAuthorities {

    const val STAFF_ADMIN = "ADMIN_STAFF"

    fun of(user: User): List<GrantedAuthority> = buildList {
        add(SimpleGrantedAuthority("ROLE_${user.role}"))
        if (user.isStaffAdmin) {
            add(SimpleGrantedAuthority(STAFF_ADMIN))
        }
    }
}
