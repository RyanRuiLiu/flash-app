package com.ryanliu.flash.shower.data

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** 浴室首页实时状态快照：所有展示字段在同一快照内一致更新。 */
data class ShowerLiveState(
    val isSocketConnected: Boolean = false,
    val deviceOnline: Boolean = false,
    val doors: List<ShowerDoor> = emptyList(),
    val clockSkewSeconds: Double = 0.0,
    val hasCompletedLiveRefresh: Boolean = false,
    val isLiveRefreshInFlight: Boolean = false,
    val liveRefreshFailed: Boolean = false,
)

/**
 * 浴室实时传输状态存储：[com.ryanliu.flash.shower.data.source.remote.ShowerLiveDataSource] 写入，
 * 仓库只读发布。拆出以避免仓库与实时数据源的双向构造依赖。
 */
@Singleton
class ShowerLiveStateStore
    @Inject
    constructor() {
        private val state = MutableStateFlow(ShowerLiveState())

        val liveState: StateFlow<ShowerLiveState> = state.asStateFlow()

        /** WSS 传输快照原子覆盖连接、在线、喷头、钟偏与首屏完成标志，保留引导进行中与失败标志。 */
        fun publishLiveState(
            isSocketConnected: Boolean,
            deviceOnline: Boolean,
            doors: List<ShowerDoor>,
            clockSkewSeconds: Double,
            hasCompletedLiveRefresh: Boolean,
        ) = update { current ->
            current.copy(
                isSocketConnected = isSocketConnected,
                deviceOnline = deviceOnline,
                doors = doors,
                clockSkewSeconds = clockSkewSeconds,
                hasCompletedLiveRefresh = hasCompletedLiveRefresh,
            )
        }

        /** 引导开始：同一快照内标记进行中并清除上一次失败。 */
        fun beginLiveRefresh() =
            update { current ->
                current.copy(isLiveRefreshInFlight = true, liveRefreshFailed = false)
            }

        /** 引导结束：清除进行中标志。 */
        fun endLiveRefresh() =
            update { current ->
                current.copy(isLiveRefreshInFlight = false)
            }

        /** 原子变换快照；值未变化时 StateFlow 按相等性自动去重。 */
        fun update(transform: (ShowerLiveState) -> ShowerLiveState) {
            state.update(transform)
        }
    }
