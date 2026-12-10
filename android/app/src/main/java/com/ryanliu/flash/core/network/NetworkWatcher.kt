package com.ryanliu.flash.core.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import com.ryanliu.flash.core.logging.OperationTrace
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("NetworkWatcher")

/**
 * 全局网络状态源：以系统默认网络的实时查询为准，网络回调仅作重算触发。
 *
 * NetworkCallback 经系统异步派发，切换期间新旧网络的回调顺序无保证；
 * 每次回调到达都重查 `activeNetwork` 与其 `NET_CAPABILITY_VALIDATED` 能力位，
 * 据此更新状态源，跃迁判定不依赖回调到达顺序：
 * - [networkEpoch]：默认网络对象变化或验证态跃迁即递增，刷新据此判定在途结果是否过期；
 * - [defaultNetwork]：当前默认网络对象（null 表示无默认网络），对象变更即默认
 *   网络切换，无论验证位是否经历不可用；
 * - [restored]：不可用 → 可用跃迁（无默认网络或未通过验证按不可用）；重放最近一次，
 *   补救无订阅期间错过的恢复，App 已关闭时发生的恢复在下次订阅时补发。
 * 刷新经统一执行器合并触发并在网络代次变化时重跑，本类不做防抖。
 */
@Singleton
class NetworkWatcher
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) : NetworkEpochSource {
        private val manager = context.getSystemService(ConnectivityManager::class.java)
        private val networkValidatedState = MutableStateFlow(computeValidated())
        private val defaultNetworkState = MutableStateFlow(manager?.activeNetwork)
        private val networkEpochState = MutableStateFlow(0L)
        private val restoredFlow =
            MutableSharedFlow<Unit>(replay = RESTORED_REPLAY, extraBufferCapacity = RESTORED_BUFFER)

        /** 当前默认网络；null 表示无默认网络。 */
        val defaultNetwork: StateFlow<Network?> = defaultNetworkState.asStateFlow()

        /** 默认网络代次：网络对象变化或验证态跃迁时递增；刷新据此判定在途结果是否过期。 */
        override val networkEpoch: StateFlow<Long> = networkEpochState.asStateFlow()

        /** 网络恢复事件（不可用→可用跃迁；重放最近一次）。 */
        val restored: SharedFlow<Unit> = restoredFlow.asSharedFlow()

        init {
            manager?.registerDefaultNetworkCallback(
                object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) {
                        refresh()
                    }

                    override fun onLost(network: Network) {
                        refresh()
                    }

                    override fun onCapabilitiesChanged(
                        network: Network,
                        networkCapabilities: NetworkCapabilities,
                    ) {
                        refresh()
                    }
                },
            )
        }

        /** 重查系统默认网络实况并更新状态源；不可用→可用跃迁发射 [restored]。 */
        private fun refresh() {
            val network = manager?.activeNetwork
            val validated =
                network
                    ?.let { manager.getNetworkCapabilities(it) }
                    ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
            // 回调来自系统 binder 线程池：跃迁判定须原子，避免并发重算漏发恢复事件。
            synchronized(this) {
                val previous = networkValidatedState.value
                val previousNetwork = defaultNetworkState.value
                defaultNetworkState.value = network
                networkValidatedState.value = validated
                if (previousNetwork != network || previous != validated) {
                    networkEpochState.value += 1
                }
                if (previous && !validated) {
                    OperationTrace.event(
                        logger = log,
                        action = "network-lost",
                        category = "network",
                        outcome = null,
                        message = "default network unavailable",
                    )
                }
                if (!previous && validated) {
                    OperationTrace.event(
                        logger = log,
                        action = "network-restored",
                        category = "network",
                        outcome = null,
                        message = "default network validated",
                    )
                    restoredFlow.tryEmit(Unit)
                }
                if (previousNetwork != null && network != null && previousNetwork != network) {
                    OperationTrace.event(
                        logger = log,
                        action = "network-default-changed",
                        category = "network",
                        outcome = null,
                        message = "default network changed",
                    )
                }
            }
        }

        /** 构造期同步初值：无默认网络或未验证按不可用处理。 */
        private fun computeValidated(): Boolean =
            manager
                ?.activeNetwork
                ?.let { manager.getNetworkCapabilities(it) }
                ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true

        private companion object {
            const val RESTORED_REPLAY = 1
            const val RESTORED_BUFFER = 1
        }
    }
