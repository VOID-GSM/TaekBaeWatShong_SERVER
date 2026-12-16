package com.example.taekbaewatshongserver.global.security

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
}
