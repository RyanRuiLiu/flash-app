package com.ryanliu.flash.core.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * 全局网络恢复事件源：默认网络「丢失 → 恢复」跃迁时发射一次。
 *
 * 注入即注册（进程级一次）。`registerDefaultNetworkCallback` 注册时会立即回调一次
 * onAvailable，以丢失标记过滤；WiFi↔蜂窝切换、飞行模式关闭均为该跃迁。
 * 消费方各自合并抖动：刷新入口已有进行中守卫，不做防抖。
 */
@Singleton
class NetworkWatcher
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) {
        private val hasLostNetwork = AtomicBoolean(false)
        private val restoredFlow = MutableSharedFlow<Unit>(extraBufferCapacity = RESTORED_BUFFER)

        /** 网络恢复事件（丢失→恢复跃迁；无订阅者时静默丢弃）。 */
        val restored: SharedFlow<Unit> = restoredFlow.asSharedFlow()

        init {
            val manager = context.getSystemService(ConnectivityManager::class.java)
            manager?.registerDefaultNetworkCallback(
                object : ConnectivityManager.NetworkCallback() {
                    override fun onLost(network: Network) {
                        hasLostNetwork.set(true)
                    }

                    override fun onAvailable(network: Network) {
                        if (hasLostNetwork.getAndSet(false)) {
                            restoredFlow.tryEmit(Unit)
                        }
                    }
                },
            )
        }

        private companion object {
            const val RESTORED_BUFFER = 1
        }
    }
