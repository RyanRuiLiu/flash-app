package com.ryanliu.flash.shower.data

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton

/** 进程内当前账密快照，供拦截器同步读取。 */
@Singleton
class ShowerCredentialsHolder
    @Inject
    constructor() {
        private val ref = AtomicReference(ShowerCredentials())
        private val hydrationLatch = CountDownLatch(1)

        /** 当前账密；无写入时为空凭据。 */
        val credentials: ShowerCredentials
            get() = ref.get()

        fun set(credentials: ShowerCredentials) {
            ref.set(credentials)
        }

        /**
         * 阻塞等待磁盘首读水合完成；仅限非主线程调用（OkHttp 工作线程）。
         * 返回 false 表示超时未水合（磁盘读取异常），调用方按当前内存凭据继续。
         */
        fun awaitHydration(timeoutMillis: Long): Boolean =
            hydrationLatch.await(timeoutMillis, TimeUnit.MILLISECONDS)

        /** 磁盘首读水合完成时置位；进程级一次，重复调用无副作用。 */
        fun markHydrated() {
            hydrationLatch.countDown()
        }
    }
