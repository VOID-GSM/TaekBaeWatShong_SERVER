package com.example.taekbaewatshongserver.global.security

import com.example.taekbaewatshongserver.domain.user.entity.AuthProvider
import com.example.taekbaewatshongserver.domain.user.entity.Role
import com.example.taekbaewatshongserver.domain.user.entity.User
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component

@Component
class AdminBootstrap(
    @Value("\${app.admin.bootstrap-email}") email: String,
) {
    private val email = email.trim().lowercase()

    fun isBootstrapEmail(candidate: String): Boolean = email.isNotEmpty() && candidate.trim().lowercase() == email

    // 팀 계정도 STAFF 관리자라 유형만으로는 학생부 선생님과 구분되지 않는다. 부트스트랩 이메일로 구분한다.
    // 운영 규칙: STAFF 관리자 초대 코드는 학생생활안전부 선생님에게만 주고, VOID 계정은 부트스트랩 계정 하나다.
    // 그래서 "부트스트랩이 아닌 STAFF = 학생부"로 본다. STAFF 코드를 다른 사람에게도 주게 되면
    // 이메일로 추론하지 말고 계정마다 연계 그룹을 저장해야 한다.
    fun isVoidTeam(user: User): Boolean = user.isStaffAdmin && isBootstrapEmail(user.email)

    // 이메일 가입(LOCAL)은 이메일 소유를 확인하지 않으므로, 같은 주소의 LOCAL 계정은 첫 관리자로 보지 않는다.
    fun isInviteCodeIssuer(user: User): Boolean = user.provider != AuthProvider.LOCAL && isBootstrapEmail(user.email)

    // 초대 코드 발급 API(`hasRole('ADMIN')` + [isInviteCodeIssuer])를 실제로 통과하는지. 키오스크는 ROLE_ADMIN이 없다.
    fun canIssueInviteCode(user: User): Boolean = user.role == Role.ADMIN && !user.isKiosk && !user.isWithdrawn && isInviteCodeIssuer(user)
}
