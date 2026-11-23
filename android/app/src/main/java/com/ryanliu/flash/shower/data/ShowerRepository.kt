package com.ryanliu.flash.shower.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.StateFlow

/** 命令成功且服务端未提供文案时的用户提示。 */
internal const val SHOWER_COMMAND_OK_MESSAGE = "操作成功"

/** 今晚延长的派生状态；[NONE] 是本机对 404 的映射，服务端不会返回。 */
enum class ShowerHoldState {
    NONE,
    PENDING,
    ARMING,
    APPLIED,
}

/** `POST /resume` 的成功结果；失败由 problem+json 走 Result.failure。 */
enum class ShowerResumeOutcome {
    RESUMED,
    CANCELLED,
    NOT_HOLDING,
}

/** 浴室状态模块内凭据与实时喷头 SSOT 的唯一仓库入口；主页与协调器仅经此触达远端。 */
@Suppress("TooManyFunctions")
interface ShowerRepository {
    /** 本地凭据；hydrate 后立刻持有当前值。 */
    val credentials: StateFlow<ShowerCredentials>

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

    /** 保存浴室凭据（apikey 与账密组），写入即持久化生效。 */
    suspend fun saveCredentials(credentials: ShowerCredentials)

    /** 喷头分配（HTTP 命令，账密随请求体）；成功携带归一后的服务端提示文案（空串表示无文案）。 */
    suspend fun assignDoor(
        doorId: Int,
        pair: ShowerCredentialPair,
    ): Result<String>

    /** 结束用水（HTTP 命令，账密随请求体）；成功携带归一后的服务端提示文案（空串表示无文案）。 */
    suspend fun settleDoor(pair: ShowerCredentialPair): Result<String>

    /** 水控板：授权出水。 */
    suspend fun waterOpen(doorNo: Int): Result<Unit>

    /** 水控板：断水。 */
    suspend fun waterClose(doorNo: Int): Result<Unit>

    /** 水控板：读各门状态位（door_no → status 原始字节）；失败携带服务端原因。 */
    suspend fun waterDoorStatuses(): Result<Map<Int, Int>>

    /** 延长服务现状：NONE / PENDING / ARMING / APPLIED。 */
    val holdState: StateFlow<ShowerHoldState>

    /** 拉取延长服务现状：设备未 hold（404）映射为 NONE 并同步状态。 */
    suspend fun refreshHoldStatus(): Result<ShowerHoldState>

    /** 登记今晚延长意图（幂等：已在延长中返回现状）并返回服务端状态。 */
    suspend fun setHold(): Result<ShowerHoldState>

    /** 恢复常规电源计划；成功区分 resumed / cancelled / not-holding。 */
    suspend fun resumePower(): Result<ShowerResumeOutcome>

    /** 实时会话控制：前后台切换。 */
    fun setAppForeground(foreground: Boolean)

    /** 实时会话控制：网络恢复。 */
    fun onNetworkAvailable()

    /** 开启连接策略并强制重连，返回引导完成信号；与 [awaitLiveBootstrap] 配对。 */
    fun beginLiveBootstrap(): CompletableDeferred<Result<Unit>>

    /** 等待引导完成；引导超时映射为超时异常以归一用户文案。 */
    suspend fun awaitLiveBootstrap(waiter: CompletableDeferred<Result<Unit>>): Result<Unit>

    /** 注册会话 Ensure 回调（连接缺失时触发主页刷新收敛）。 */
    fun setLiveSessionEnsureHandler(handler: () -> Unit)

    fun setLiveRefreshInFlight(inFlight: Boolean)

    fun applyLiveRefreshOutcome(result: Result<Unit>)
}
