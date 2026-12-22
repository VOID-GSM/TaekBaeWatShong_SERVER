package com.example.taekbaewatshongserver.global.security

import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.global.security.oauth.AuthController
import org.springframework.security.core.GrantedAuthority
import org.springframework.security.oauth2.core.user.OAuth2User

class UserPrincipal(
    val user: User,
    /** [UserAuthorities.of]로 만든 권한. JWT 필터와 같은 정의를 쓰도록 만드는 쪽에서 넘긴다. */
    private val authorities: Collection<GrantedAuthority>,
    private val attributes: Map<String, Any> = emptyMap(),
    /** 로그인을 시작한 앱. 성공 후 어느 앱으로 돌려보낼지 정한다. OAuth 로그인 외에는 쓰지 않는다. */
    val loginType: AuthController.LoginType = AuthController.LoginType.CLIENT,
) : OAuth2User {

    override fun getAttributes(): Map<String, Any> = attributes

    override fun getAuthorities(): Collection<GrantedAuthority> = authorities

    override fun getName(): String = user.id.toString()
}
