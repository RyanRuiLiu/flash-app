package com.ryanliu.flash.penguinlife.session

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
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
    private val hydrationLatch = CountDownLatch(1)

    val session: PenguinLifeSession
        get() = reference.get()

    fun set(session: PenguinLifeSession) {
        reference.set(session)
    }

    /**
     * 阻塞等待磁盘首读水合完成；仅限非主线程调用（OkHttp 工作线程）。
     * 返回 false 表示超时未水合（磁盘读取异常），调用方按当前内存会话继续。
     */
    fun awaitHydration(timeoutMillis: Long): Boolean =
        hydrationLatch.await(timeoutMillis, TimeUnit.MILLISECONDS)

    /** 磁盘首读水合完成时置位；进程级一次，重复调用无副作用。 */
    fun markHydrated() {
        hydrationLatch.countDown()
    }
}
