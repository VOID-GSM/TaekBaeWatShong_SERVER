package com.example.taekbaewatshongserver.domain.user.service

import com.example.taekbaewatshongserver.domain.user.dto.UserResponse
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.global.security.AdminBootstrap
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
@Transactional(readOnly = true)
class UserService(
    private val adminBootstrap: AdminBootstrap,
) {

    fun getMe(user: User): UserResponse = UserResponse.from(
        user = user,
        voidTeam = adminBootstrap.isVoidTeam(user),
        canIssueAdminInviteCode = adminBootstrap.canIssueInviteCode(user),
    )
}
