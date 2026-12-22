package com.example.taekbaewatshongserver.global.security.jwt

import com.example.taekbaewatshongserver.domain.user.repository.UserRepository
import com.example.taekbaewatshongserver.global.security.AdminBootstrap
import com.example.taekbaewatshongserver.global.security.UserAuthorities
import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.http.HttpMethod
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.web.util.matcher.AntPathRequestMatcher
import org.springframework.security.web.util.matcher.RequestMatcher
import org.springframework.web.filter.OncePerRequestFilter

class JwtAuthenticationFilter(
    private val jwtTokenProvider: JwtTokenProvider,
    private val userRepository: UserRepository,
    private val adminBootstrap: AdminBootstrap,
) : OncePerRequestFilter() {

    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        filterChain: FilterChain,
    ) {
        val token = resolveToken(request)
        val claims = token?.let {
            if (EXPIRED_TOKEN_ALLOWED.matches(request)) {
                jwtTokenProvider.getClaimsAllowingExpired(it)
            } else {
                jwtTokenProvider.getClaims(it)
            }
        }

        if (claims != null) {
            val userId = claims.subject.toLong()
            val user = userRepository.findById(userId).orElse(null)

            // 탈퇴한 계정은 행이 남아 있으므로, 남은 액세스 토큰으로 인증되지 않게 따로 막는다.
            if (user != null && !user.isWithdrawn) {
                val authentication = UsernamePasswordAuthenticationToken(
                    user,
                    null,
                    UserAuthorities.of(user, adminBootstrap),
                )
                SecurityContextHolder.getContext().authentication = authentication
            }
        }

        filterChain.doFilter(request, response)
    }

    private fun resolveToken(request: HttpServletRequest): String? {
        val bearer = request.getHeader("Authorization")
        return if (bearer != null && bearer.startsWith("Bearer ")) bearer.substring(7) else null
    }

    companion object {
        /**
         * 액세스 토큰이 만료돼도 서명만 맞으면 인증해 주는 요청.
         *
         * refresh token까지 만료되었거나 재발급에 실패하면 앱은 만료된 액세스 토큰만 가진 채 로그아웃한다.
         * 로그아웃하면서 이 기기의 푸시 토큰을 지우지 못하면 이전 계정의 알림이 계속 가므로, 이 정리 요청만 만료를 허용한다.
         * 본인 소유 토큰만 지우는 조건은 서비스에서 그대로 지킨다. 다른 요청은 만료된 토큰을 받지 않는다.
         */
        private val EXPIRED_TOKEN_ALLOWED: RequestMatcher =
            AntPathRequestMatcher("/notification/token", HttpMethod.DELETE.name())
    }
}
