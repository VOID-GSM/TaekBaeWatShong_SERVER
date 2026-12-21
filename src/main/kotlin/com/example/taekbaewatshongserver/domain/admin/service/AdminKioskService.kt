package com.example.taekbaewatshongserver.domain.admin.service

import com.example.taekbaewatshongserver.domain.admin.dto.response.AdminKioskListResponse
import com.example.taekbaewatshongserver.domain.kiosk.service.KioskSessionService
import com.example.taekbaewatshongserver.domain.user.entity.AdminType
import com.example.taekbaewatshongserver.domain.user.entity.Role
import com.example.taekbaewatshongserver.domain.user.repository.UserRepository
import com.example.taekbaewatshongserver.domain.user.service.UserWithdrawalService
import com.example.taekbaewatshongserver.global.exception.UserException
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
@Transactional(readOnly = true)
class AdminKioskService(
    private val userRepository: UserRepository,
    private val userWithdrawalService: UserWithdrawalService,
    private val kioskSessionService: KioskSessionService,
) {
    fun getKiosks(): AdminKioskListResponse = AdminKioskListResponse.from(userRepository.findAllByRoleAndAdminTypeAndWithdrawnAtIsNullOrderByIdAsc(Role.ADMIN, AdminType.KIOSK))

    /**
     * 분실·교체한 키오스크 계정을 탈퇴 처리한다. 리프레시 토큰을 지우고, 남은 액세스 토큰은 JWT 필터가 탈퇴 계정이라 거부한다.
     * 그 키오스크에서 열려 있던 사람 세션도 함께 닫는다.
     */
    @Transactional
    fun deactivate(userId: Long) {
        val kiosk = userRepository.findByIdOrNull(userId)
            ?.takeIf { it.isKiosk && !it.isWithdrawn }
            ?: throw UserException.NotFound("키오스크 계정을 찾을 수 없습니다.")
        kioskSessionService.closeAllOf(kiosk)
        userWithdrawalService.withdraw(kiosk)
    }
}
