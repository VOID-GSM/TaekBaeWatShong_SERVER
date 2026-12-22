package com.example.taekbaewatshongserver.domain.admin.service

import com.example.taekbaewatshongserver.domain.admin.dto.response.AdminLocalAccountListResponse
import com.example.taekbaewatshongserver.domain.user.entity.AuthProvider
import com.example.taekbaewatshongserver.domain.user.entity.Role
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.domain.user.repository.UserRepository
import com.example.taekbaewatshongserver.domain.user.service.UserWithdrawalService
import com.example.taekbaewatshongserver.global.exception.UserException
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/**
 * 이메일 가입(LOCAL) 계정 관리. 이메일 가입은 이메일 소유를 확인하지 않으므로,
 * 소셜 로그인과 충돌하는 LOCAL 계정을 학생생활안전부 관리자가 찾아 정리할 수 있게 한다.
 */
@Service
@Transactional(readOnly = true)
class AdminLocalAccountService(
    private val userRepository: UserRepository,
    private val userWithdrawalService: UserWithdrawalService,
) {
    fun search(email: String): AdminLocalAccountListResponse {
        val account = userRepository.findByEmailAndProviderAndWithdrawnAtIsNull(email.trim(), AuthProvider.LOCAL)
        return AdminLocalAccountListResponse.from(listOfNotNull(account))
    }

    /**
     * 회원 탈퇴와 같은 경로로 처리한다. 탈퇴하면 이메일이 다시 겹치지 않는 값으로 바뀌므로, 원래 주소로 소셜 로그인하면 새 계정이 만들어진다.
     */
    @Transactional
    fun deactivate(admin: User, userId: Long) {
        if (admin.id == userId) throw UserException.SelfDeactivation()
        val target = userRepository.findByIdOrNull(userId)
            ?.takeIf { it.provider == AuthProvider.LOCAL && !it.isWithdrawn }
            ?: throw UserException.NotFound("이메일 가입 계정을 찾을 수 없습니다.")
        if (target.role == Role.ADMIN) throw UserException.AdminDeactivation()
        try {
            userWithdrawalService.withdraw(target)
        } catch (e: UserException.HasArrivedParcel) {
            throw UserException.HasArrivedParcel(HAS_ARRIVED_PARCEL_MESSAGE)
        }
    }

    companion object {
        const val HAS_ARRIVED_PARCEL_MESSAGE = "도착했지만 아직 찾아가지 않은 택배가 있는 계정은 비활성화할 수 없습니다. 택배를 처리한 뒤 다시 시도해주세요."
    }
}
