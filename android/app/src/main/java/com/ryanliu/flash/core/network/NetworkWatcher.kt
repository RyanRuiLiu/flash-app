package com.ryanliu.flash.core.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 全局网络可用性事件源：默认网络「失去互联网 → 重新可用」跃迁时发射（含重放 1）。
 *
 * 注入即注册（进程级一次）。监听两个维度：
 * - 默认网络丢失/可用（onLost / onAvailable）；
 * - 默认网络 `NET_CAPABILITY_VALIDATED` 能力位——WiFi 已连接但无互联网的僵尸期
 *   不产生默认网络跃迁，仅能力位变化。
 *
 * 任一维度经历「不可用 → 可用」跃迁即发射；replay 1 补救无订阅期间错过的
 * 恢复事件（App 已关闭时发生的恢复，下次打开首页补刷一次）。
 * 消费方各自合并抖动：刷新入口已有进行中守卫，不做防抖。
 */
@Singleton
class NetworkWatcher
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) {
        private val hasNetworkLost = AtomicBoolean(false)
        private val hasNetworkInvalid = AtomicBoolean(false)
        private val networkValidatedState = MutableStateFlow(initialValidated(context))
        private val restoredFlow =
            MutableSharedFlow<Unit>(replay = RESTORED_REPLAY, extraBufferCapacity = RESTORED_BUFFER)

        /** 当前默认网络是否已通过互联网验证。 */
        val isNetworkValidated: StateFlow<Boolean> = networkValidatedState.asStateFlow()

        /** 网络恢复事件（失去互联网→重新可用跃迁；重放最近一次）。 */
        val restored: SharedFlow<Unit> = restoredFlow.asSharedFlow()

        init {
            val manager = context.getSystemService(ConnectivityManager::class.java)
            manager?.registerDefaultNetworkCallback(
                object : ConnectivityManager.NetworkCallback() {
                    override fun onLost(network: Network) {
                        markUnavailable()
                    }

                    override fun onCapabilitiesChanged(
                        network: Network,
                        networkCapabilities: NetworkCapabilities,
                    ) {
                        val validated =
                            networkCapabilities
                                .hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                        networkValidatedState.value = validated
                        if (!validated) {
                            markUnavailable()
                        } else if (markAvailableIfWasUnavailable()) {
                            restoredFlow.tryEmit(Unit)
                        }
                    }
                },
            )
        }

        /**
         * 挂起等待默认网络通过互联网验证；超时返回当前态（false）。
         * 已验证时立即返回 true。
         */
        suspend fun awaitValidated(timeoutMillis: Long): Boolean =
            if (networkValidatedState.value) {
                true
            } else {
                withTimeoutOrNull(timeoutMillis) {
                    networkValidatedState.first { it }
                } ?: networkValidatedState.value
            }

        private fun markUnavailable() {
            hasNetworkLost.set(true)
            hasNetworkInvalid.set(true)
            networkValidatedState.value = false
        }

        private fun markAvailableIfWasUnavailable(): Boolean =
            hasNetworkLost.getAndSet(false) or hasNetworkInvalid.getAndSet(false)

        private companion object {
            const val RESTORED_REPLAY = 1
            const val RESTORED_BUFFER = 1

            /** 注册回调前的同步初值：无默认网络或未验证按不可用处理。 */
            fun initialValidated(context: Context): Boolean =
                context.getSystemService(ConnectivityManager::class.java)?.let { manager ->
                    manager.activeNetwork?.let { network ->
                        manager.getNetworkCapabilities(network)?.hasCapability(
                            NetworkCapabilities.NET_CAPABILITY_VALIDATED,
                        ) ?: false
                    } ?: false
                } ?: false
        }
    }
