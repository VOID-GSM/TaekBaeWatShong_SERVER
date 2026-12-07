package com.example.taekbaewatshongserver.domain.chat.repository

interface ChatBlockPair {
    val blockerId: Long
    val blockedId: Long
}
