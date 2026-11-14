package com.ryanliu.flash.penguinlife.session

import java.util.concurrent.atomic.AtomicReference

/**
 * 胖乖生活登录会话。空串 [token] 表示未登录。
 */
data class PenguinLifeSession(
    val token: String = "",
    val phone: String = "",
) {
    val isLoggedIn: Boolean
        get() = token.isNotBlank()
}

/**
 * 会话内存 SSOT：鉴权拦截器与仓储按请求同步读取。
 */
class PenguinLifeSessionHolder {
    private val reference = AtomicReference(PenguinLifeSession())

    val session: PenguinLifeSession
        get() = reference.get()

    fun set(session: PenguinLifeSession) {
        reference.set(session)
    }
}
