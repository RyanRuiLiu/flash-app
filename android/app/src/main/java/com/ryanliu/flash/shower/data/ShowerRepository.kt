package com.ryanliu.flash.shower.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.StateFlow

/** 命令成功且服务端未提供文案时的用户提示。 */
internal const val SHOWER_COMMAND_OK_MESSAGE = "操作成功"

/** 浴室状态模块内凭据与实时喷头 SSOT 的唯一仓库入口；主页与协调器仅经此触达远端。 */
@Suppress("TooManyFunctions")
interface ShowerRepository {
    /** 本地账号密码对；hydrate 后立刻持有当前值。 */
    val credentials: StateFlow<ShowerCredentials>

    /** 实时状态单一快照（连接、在线、喷头、钟偏、首屏完成、引导中、失败）。 */
    val liveState: StateFlow<ShowerLiveState>

    /** 保存浴室账号密码对，写入即持久化生效。 */
    suspend fun saveCredentials(credentials: ShowerCredentials)

    /** 喷头分配（HTTP 命令，账密随请求体）；成功携带归一后的服务端提示文案（空串表示无文案）。 */
    suspend fun assignDoor(
        doorId: Int,
        pair: ShowerCredentialPair,
    ): Result<String>

    /** 结束用水（HTTP 命令，账密随请求体）；成功携带归一后的服务端提示文案（空串表示无文案）。 */
    suspend fun settleDoor(pair: ShowerCredentialPair): Result<String>

    /** 释放喷头（HTTP 命令，仅喷头号）；成功携带归一后的服务端提示文案（空串表示无文案）。 */
    suspend fun releaseDoor(doorNo: Int): Result<String>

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

    /** 登记今晚延长服务意图（幂等：已在延长中返回现状）并返回服务端状态。 */
    suspend fun setHold(): Result<ShowerHoldState>

    /** 恢复常规电源计划；成功区分 resumed / cancelled / not-holding。 */
    suspend fun resumePower(): Result<ShowerResumeOutcome>

    /** 实时会话控制：前后台切换。 */
    fun setAppForeground(foreground: Boolean)

    /** 实时会话控制：默认网络变更（传输路径变更，实时连接作废重建）。 */
    fun onDefaultNetworkChanged()

    /** 开启连接策略并强制重连，返回引导完成信号；与 [awaitLiveBootstrap] 配对。 */
    fun beginLiveBootstrap(): CompletableDeferred<Result<Unit>>

    /** 等待引导完成；引导超时映射为超时异常以归一用户文案。 */
    suspend fun awaitLiveBootstrap(waiter: CompletableDeferred<Result<Unit>>): Result<Unit>

    /** 核对权威快照（设备在线与喷头列表）；推送优先，后到的快照不覆盖。 */
    suspend fun reconcileLiveState(): Result<Unit>

    /** 注册会话 Ensure 回调（连接缺失时触发主页刷新收敛）。 */
    fun setLiveSessionEnsureHandler(handler: () -> Unit)

    /** 标记引导刷新开始（同一快照内清除上次失败）。 */
    fun beginLiveRefresh()

    /** 标记引导刷新结束。 */
    fun endLiveRefresh()
}
