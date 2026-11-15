package com.ryanliu.flash.shower.data

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 浴室实时传输状态存储：[com.ryanliu.flash.shower.data.source.remote.ShowerLiveDataSource] 写入，
 * 仓库只读发布。拆出以避免仓库与实时数据源的双向构造依赖。
 */
@Singleton
class ShowerLiveStateStore
    @Inject
    constructor() {
        private val isSocketConnectedState = MutableStateFlow(false)
        private val deviceOnlineState = MutableStateFlow(false)
        private val doorsState = MutableStateFlow<List<ShowerDoor>>(emptyList())
        private val clockSkewSecondsState = MutableStateFlow(0.0)
        private val hasCompletedLiveRefreshState = MutableStateFlow(false)
        private val liveRefreshFailedState = MutableStateFlow(false)
        private val liveRefreshErrorsFlow = MutableSharedFlow<String>(extraBufferCapacity = 1)

        val isSocketConnected: StateFlow<Boolean> = isSocketConnectedState.asStateFlow()

        val deviceOnline: StateFlow<Boolean> = deviceOnlineState.asStateFlow()

        val doors: StateFlow<List<ShowerDoor>> = doorsState.asStateFlow()

        val clockSkewSeconds: StateFlow<Double> = clockSkewSecondsState.asStateFlow()

        val hasCompletedLiveRefresh: StateFlow<Boolean> = hasCompletedLiveRefreshState.asStateFlow()

        val liveRefreshFailed: StateFlow<Boolean> = liveRefreshFailedState.asStateFlow()

        val liveRefreshErrors: SharedFlow<String> = liveRefreshErrorsFlow

        /** WSS 传输状态整体发布（连接/在线/喷头/钟偏/首屏）。 */
        fun publishLiveState(
            isSocketConnected: Boolean,
            deviceOnline: Boolean,
            doors: List<ShowerDoor>,
            clockSkewSeconds: Double,
            hasCompletedLiveRefresh: Boolean,
        ) {
            isSocketConnectedState.value = isSocketConnected
            deviceOnlineState.value = deviceOnline
            doorsState.value = doors
            clockSkewSecondsState.value = clockSkewSeconds
            hasCompletedLiveRefreshState.value = hasCompletedLiveRefresh
        }

        /** 引导刷新结果落地：成功清失败标志；失败置标志并发射一次性用户文案。 */
        fun applyLiveRefreshOutcome(
            result: Result<Unit>,
            errorMessage: String?,
        ) {
            if (result.isSuccess) {
                liveRefreshFailedState.value = false
            } else {
                liveRefreshFailedState.value = true
                if (!errorMessage.isNullOrBlank()) {
                    liveRefreshErrorsFlow.tryEmit(errorMessage.trim())
                }
            }
        }
    }
