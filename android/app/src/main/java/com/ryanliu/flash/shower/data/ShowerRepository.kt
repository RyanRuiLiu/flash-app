package com.ryanliu.flash.shower.data

import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

/** 浴室状态模块内偏好、账密与实时喷头 SSOT 的唯一仓库入口。 */
interface ShowerRepository {
    /** 本地偏好；hydrate 后立刻持有当前值。 */
    val preferences: StateFlow<ShowerPreferences>

    /** 本地账密；hydrate 后立刻持有当前值。 */
    val credentials: StateFlow<ShowerCredentials>

    /** 账户代数；凭据变化时递增。 */
    val accountRevision: StateFlow<Long>

    /** 本机 WSS 是否已连接。 */
    val isLiveSocketConnected: StateFlow<Boolean>

    /** 设备是否在线。 */
    val deviceOnline: StateFlow<Boolean>

    /** 当前喷头列表。 */
    val doors: StateFlow<List<ShowerDoor>>

    /** 时钟偏差（客户端秒 − 服务端秒）。 */
    val clockSkewSeconds: StateFlow<Double>

    /** 是否已完成当前连接的 live 首屏。 */
    val hasCompletedLiveRefresh: StateFlow<Boolean>

    /** 主页 live bootstrap 刷新进行中。 */
    val isLiveRefreshInFlight: StateFlow<Boolean>

    /** 最近一次 bootstrap 刷新是否失败。 */
    val liveRefreshFailed: StateFlow<Boolean>

    /** bootstrap 失败的一次性用户文案流（Toast 通道，不回放）。 */
    val liveRefreshErrors: SharedFlow<String>

    suspend fun setEnabled(enabled: Boolean)

    suspend fun saveCredentials(credentials: ShowerCredentials)

    suspend fun clearCredentials()

    fun publishLiveState(
        isSocketConnected: Boolean,
        deviceOnline: Boolean,
        doors: List<ShowerDoor>,
        clockSkewSeconds: Double,
        hasCompletedLiveRefresh: Boolean,
    )

    fun setLiveRefreshInFlight(inFlight: Boolean)

    fun applyLiveRefreshOutcome(
        result: Result<Unit>,
        errorMessage: String? = null,
    )
}
