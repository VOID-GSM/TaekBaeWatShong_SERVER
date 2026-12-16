package com.example.taekbaewatshongserver.domain.chat.dto.response

data class ChatBlockState(
    val blockedByMe: Boolean,
    val blockedByPartner: Boolean,
) {
    val blocked: Boolean
        get() = blockedByMe || blockedByPartner

    companion object {
        val NONE = ChatBlockState(blockedByMe = false, blockedByPartner = false)
    }
}
