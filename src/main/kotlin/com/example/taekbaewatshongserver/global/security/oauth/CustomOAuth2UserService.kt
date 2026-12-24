package com.example.taekbaewatshongserver.global.security.oauth

import com.example.taekbaewatshongserver.domain.admin.service.AdminInviteCodeService
import com.example.taekbaewatshongserver.domain.auth.service.AppleTokenService
import com.example.taekbaewatshongserver.domain.user.entity.AdminType
import com.example.taekbaewatshongserver.domain.user.entity.AuthProvider
import com.example.taekbaewatshongserver.domain.user.entity.Role
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.domain.user.repository.UserRepository
import com.example.taekbaewatshongserver.global.exception.AdminInviteCodeException
import com.example.taekbaewatshongserver.global.security.AdminBootstrap
import com.example.taekbaewatshongserver.global.security.UserAuthorities
import com.example.taekbaewatshongserver.global.security.UserPrincipal
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpSession
import org.slf4j.LoggerFactory
import org.springframework.security.oauth2.client.userinfo.DefaultOAuth2UserService
import org.springframework.security.oauth2.client.userinfo.OAuth2UserRequest
import org.springframework.security.oauth2.core.OAuth2AuthenticationException
import org.springframework.security.oauth2.core.OAuth2Error
import org.springframework.security.oauth2.core.user.OAuth2User
import org.springframework.stereotype.Service
import org.springframework.web.context.request.RequestContextHolder
import org.springframework.web.context.request.ServletRequestAttributes

@Service
class CustomOAuth2UserService(
    private val userRepository: UserRepository,
    private val adminInviteCodeService: AdminInviteCodeService,
    private val adminBootstrap: AdminBootstrap,
    private val appleIdTokenVerifier: AppleIdTokenVerifier,
    private val appleTokenService: AppleTokenService,
) : DefaultOAuth2UserService() {

    private val log = LoggerFactory.getLogger(javaClass)

    // 실패 핸들러는 AuthenticationException만 받는다. 그 밖의 예외(제공자 응답에 식별자 속성이 없을 때의 IllegalArgumentException 등)는
    // 콜백에서 500 화면으로 끝나 앱이 돌아오지 못하므로, 원인을 남기고 OAuth2 실패로 바꿔 앱으로 리다이렉트되게 한다.
    override fun loadUser(userRequest: OAuth2UserRequest): OAuth2User = try {
        loadUserOrThrow(userRequest)
    } catch (e: OAuth2AuthenticationException) {
        throw e
    } catch (e: RuntimeException) {
        log.error("OAuth2 사용자 정보 처리 실패: registrationId={}", userRequest.clientRegistration.registrationId, e)
        throw OAuth2AuthenticationException(OAuth2Error("user_info_error"), "로그인 정보를 처리하지 못했습니다. 잠시 후 다시 시도해주세요", e)
    }

    private fun loadUserOrThrow(userRequest: OAuth2UserRequest): OAuth2User {
        val session = currentSession()
        // 어떤 실패 경로에서도 코드가 세션에 남지 않도록, 예외가 날 수 있는 작업보다 먼저 꺼내고 지운다.
        val inviteCode = session.getAttribute(AuthController.ADMIN_INVITE_CODE_SESSION_KEY) as String?
        session.removeAttribute(AuthController.ADMIN_INVITE_CODE_SESSION_KEY)

        val registrationId = userRequest.clientRegistration.registrationId
        val attributes: Map<String, Any>
        val userInfo: OAuth2UserInfo
        if (registrationId == AuthController.PROVIDER_APPLE) {
            // id_token 검증·사용자 조회보다 먼저 막아, 일반 로그인 세션으로 Apple 콜백을 타도 아무것도 만들지 않는다.
            requireAdminLoginForApple(session)
            attributes = appleIdTokenVerifier.verify(
                userRequest.additionalParameters[ID_TOKEN_PARAMETER] as? String,
                userRequest.clientRegistration.clientId,
            )
            userInfo = AppleOAuth2UserInfo(attributes, AppleOAuth2UserInfo.parseName(currentRequest().getParameter(AppleOAuth2UserInfo.USER_PARAMETER)))
        } else {
            attributes = super.loadUser(userRequest).attributes
            userInfo = when (registrationId) {
                AuthController.PROVIDER_DATAGSM -> DataGsmOAuth2UserInfo(attributes)
                else -> GoogleOAuth2UserInfo(attributes)
            }
        }
        val provider = when (registrationId) {
            AuthController.PROVIDER_DATAGSM -> AuthProvider.DATAGSM
            AuthController.PROVIDER_APPLE -> AuthProvider.APPLE
            else -> AuthProvider.GOOGLE
        }
        requireActiveAccount(userInfo)

        val loginType = session.getAttribute(AuthController.LOGIN_TYPE_SESSION_KEY) as String?
            ?: throw OAuth2AuthenticationException(
                OAuth2Error("login_type_required"),
                "/auth/login?role=STUDENT|TEACHER 또는 /auth/admin/login 으로 로그인해주세요",
            )

        val type = AuthController.LoginType.valueOf(loginType)
        val user = when (type) {
            AuthController.LoginType.ADMIN -> resolveAdminUser(userInfo, provider, inviteCode)
            AuthController.LoginType.CLIENT -> {
                val existing = userRepository.findByEmail(userInfo.email)
                rejectLocalAccount(existing, LOCAL_ACCOUNT_CLIENT_MESSAGE)
                if (existing != null) {
                    applyUserInfo(existing, userInfo)
                    userRepository.save(existing)
                } else {
                    userRepository.save(
                        User(
                            email = userInfo.email,
                            name = userInfo.name,
                            provider = provider,
                            providerId = userInfo.id,
                            role = resolveSignupRole(session, userInfo),
                            studentNumber = (userInfo as? DataGsmOAuth2UserInfo)?.studentNumber,
                            studentCouncil = (userInfo as? DataGsmOAuth2UserInfo)?.isStudentCouncil,
                        ),
                    )
                }
            }
        }

        if (provider == AuthProvider.APPLE) {
            saveAppleRefreshToken(user, userRequest)
        }

        session.removeAttribute(AuthController.LOGIN_TYPE_SESSION_KEY)
        return UserPrincipal(user, UserAuthorities.of(user, adminBootstrap), attributes, type)
    }

    // 탈퇴할 때 Apple에 폐기를 요청하려고 저장한다. 관리자로 확인된 계정만 남기며, Apple이 토큰을 주지 않았으면 그 로그인은 건너뛴다.
    private fun saveAppleRefreshToken(user: User, userRequest: OAuth2UserRequest) {
        val refreshToken = userRequest.additionalParameters[DelegatingAuthorizationCodeTokenResponseClient.APPLE_REFRESH_TOKEN_PARAMETER] as? String
        if (refreshToken.isNullOrBlank()) {
            log.warn("Apple 토큰 응답에 refresh_token이 없어 저장하지 못했습니다: userId={}", user.id)
            return
        }
        appleTokenService.save(user, refreshToken)
    }

    private fun requireAdminLoginForApple(session: HttpSession) {
        val loginType = session.getAttribute(AuthController.LOGIN_TYPE_SESSION_KEY) as String?
        if (loginType != AuthController.LoginType.ADMIN.name) {
            throw OAuth2AuthenticationException(
                OAuth2Error("apple_admin_only"),
                "Apple 로그인은 관리자 로그인에서만 사용할 수 있습니다",
            )
        }
    }

    internal fun resolveAdminUser(userInfo: OAuth2UserInfo, provider: AuthProvider, inviteCode: String?): User {
        val existing = userRepository.findByEmail(userInfo.email)

        if (existing != null && existing.role == Role.ADMIN) {
            applyUserInfo(existing, userInfo)
            return userRepository.save(existing)
        }

        // 부트스트랩은 관리자가 한 명도 없을 때만 인정한다. 한 명이라도 있으면 초대 코드 경로로 넘어간다.
        if (adminBootstrap.isBootstrapEmail(userInfo.email) && !userRepository.existsByRoleAndWithdrawnAtIsNull(Role.ADMIN)) {
            rejectLocalAccount(existing, LOCAL_ACCOUNT_ADMIN_MESSAGE)
            if (existing != null) {
                applyUserInfo(existing, userInfo)
                existing.promoteToAdmin(BOOTSTRAP_ADMIN_TYPE)
                return userRepository.save(existing)
            }
            return userRepository.save(newAdminUser(userInfo, provider, BOOTSTRAP_ADMIN_TYPE))
        }

        if (inviteCode != null) {
            // consume보다 먼저 검사해야 거절된 시도가 코드 인원을 쓰지 않는다.
            rejectLocalAccount(existing, LOCAL_ACCOUNT_ADMIN_MESSAGE)
            val candidate = existing?.also { applyUserInfo(it, userInfo) } ?: newAdminUser(userInfo, provider)
            // AdminInviteCodeException은 AuthenticationException이 아니라서 그대로 던지면 실패 핸들러를 거치지 않고 500이 된다.
            return try {
                adminInviteCodeService.consume(inviteCode, candidate)
            } catch (e: AdminInviteCodeException) {
                throw OAuth2AuthenticationException(OAuth2Error("invalid_invite_code"), e.message)
            }
        }

        throw OAuth2AuthenticationException(OAuth2Error("not_admin"), "관리자 계정이 아닙니다")
    }

    // 이메일 가입은 이메일 소유를 확인하지 않으므로, 같은 이메일의 LOCAL 계정은 소셜 로그인과 연결하지 않는다.
    // 일반 로그인, 관리자 로그인의 부트스트랩·초대 코드 경로에 쓰고, 안내 문구만 경로에 맞춰 다르게 준다.
    private fun rejectLocalAccount(existing: User?, message: String) {
        if (existing != null && existing.provider == AuthProvider.LOCAL) {
            throw OAuth2AuthenticationException(OAuth2Error("local_account"), message)
        }
    }

    // 초대 코드 경로는 consume이 코드에 지정된 유형을 채우므로 adminType을 넘기지 않는다.
    private fun newAdminUser(userInfo: OAuth2UserInfo, provider: AuthProvider, adminType: AdminType? = null) = User(
        email = userInfo.email,
        name = userInfo.name,
        provider = provider,
        providerId = userInfo.id,
        role = Role.ADMIN,
        adminType = adminType,
    )

    private fun resolveSignupRole(session: HttpSession, userInfo: OAuth2UserInfo): Role {
        val requestedRoleName = session.getAttribute(AuthController.SIGNUP_ROLE_SESSION_KEY) as String?
        session.removeAttribute(AuthController.SIGNUP_ROLE_SESSION_KEY)

        if (userInfo is DataGsmOAuth2UserInfo) {
            val resolvedRole = when (userInfo.objectType) {
                "STUDENT" -> Role.STUDENT
                "TEACHER" -> Role.TEACHER
                else -> throw OAuth2AuthenticationException(
                    OAuth2Error("unsupported_object_type"),
                    "DataGSM 계정 유형(${userInfo.objectType})을 지원하지 않습니다",
                )
            }
            if (requestedRoleName != null && requestedRoleName != resolvedRole.name) {
                throw OAuth2AuthenticationException(
                    OAuth2Error("role_mismatch"),
                    "요청한 role($requestedRoleName)과 DataGSM 계정 유형(${userInfo.objectType})이 일치하지 않습니다",
                )
            }
            return resolvedRole
        }

        val roleName = requestedRoleName
            ?: throw OAuth2AuthenticationException(
                OAuth2Error("role_required"),
                "회원가입을 위해 /auth/login?role=STUDENT 또는 /auth/login?role=TEACHER 로 로그인해주세요",
            )
        return Role.valueOf(roleName)
    }

    private fun applyUserInfo(user: User, userInfo: OAuth2UserInfo) {
        val hasKnownName = when (userInfo) {
            is DataGsmOAuth2UserInfo -> userInfo.hasKnownName
            is AppleOAuth2UserInfo -> userInfo.hasKnownName
            else -> true
        }
        if (hasKnownName) {
            user.name = userInfo.name
        }
        // 학생회 여부는 DataGSM만 알려 준다. 다른 제공자 로그인은 기존 값을 건드리지 않고, DataGSM 로그인 때마다 다시 맞춰 임기가 끝나면 꺼진다.
        if (userInfo is DataGsmOAuth2UserInfo) {
            user.studentNumber = userInfo.studentNumber
            // 이메일 가입은 이메일 소유를 확인하지 않는다. 남이 먼저 만든 LOCAL 계정을 학생회로 표시하면 그 비밀번호를 아는 사람이 다른 학생의 상담을 받게 된다.
            user.studentCouncil = user.provider != AuthProvider.LOCAL && userInfo.isStudentCouncil
        }
    }

    internal fun requireActiveAccount(userInfo: OAuth2UserInfo) {
        if (userInfo is DataGsmOAuth2UserInfo && userInfo.status != "ACTIVE") {
            throw OAuth2AuthenticationException(
                OAuth2Error("inactive_account"),
                "DataGSM 계정 상태(${userInfo.status})로는 로그인할 수 없습니다",
            )
        }
        if (userInfo is AppleOAuth2UserInfo) {
            userInfo.requireVerifiedEmail()
        }
    }

    private fun currentSession(): HttpSession = currentRequest().session

    private fun currentRequest(): HttpServletRequest = (RequestContextHolder.currentRequestAttributes() as ServletRequestAttributes).request

    companion object {
        const val ID_TOKEN_PARAMETER = "id_token"

        const val LOCAL_ACCOUNT_CLIENT_MESSAGE = "이메일로 가입한 계정입니다. 이메일 로그인으로 로그인해주세요"
        const val LOCAL_ACCOUNT_ADMIN_MESSAGE = "이메일로 가입한 계정은 소셜 로그인으로 관리자 등록을 할 수 없습니다. 이메일 관리자 가입에서 초대 코드를 입력해주세요"

        // 첫 관리자는 학생생활안전부 계정이므로 학생·선생님 문의 채팅을 받는 STAFF로 등록한다.
        val BOOTSTRAP_ADMIN_TYPE = AdminType.STAFF
    }
}
