package com.ryanliu.flash.shower.data

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton

/** 进程内当前账号会话快照，供拦截器同步读取。 */
@Singleton
class ShowerAuthSessionHolder
    @Inject
    constructor() {
        private val ref = AtomicReference(ShowerAuthSession())
        private val hydrationLatch = CountDownLatch(1)

        /** 当前会话；无写入时为空会话。 */
        val session: ShowerAuthSession
            get() = ref.get()

        fun set(session: ShowerAuthSession) {
            ref.set(session)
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
