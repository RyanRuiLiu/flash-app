package com.ryanliu.flash.penguinlife

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ryanliu.flash.core.logging.OperationTrace
import com.ryanliu.flash.core.network.NetworkWatcher
import com.ryanliu.flash.core.network.RefreshExecutor
import com.ryanliu.flash.penguinlife.data.PenguinLifeDevice
import com.ryanliu.flash.penguinlife.data.PenguinLifeWaterFilterDevices
import com.ryanliu.flash.penguinlife.data.PenguinLifeWaterFilterStore
import com.ryanliu.flash.penguinlife.data.PenguinLifeWaterHomeStats
import com.ryanliu.flash.penguinlife.data.PenguinLifeWaterRepository
import com.ryanliu.flash.penguinlife.data.aggregateWaterStats
import com.ryanliu.flash.penguinlife.data.nextWaterFilterGoodsId
import com.ryanliu.flash.penguinlife.session.PenguinLifeLocalSessionStore
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.IOException
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("PenguinLifeWaterCardViewModel")
private const val FILTER_ALL_LABEL = "全部"

/** 喝水记录卡刷新状态。 */
internal data class PenguinLifeWaterRefreshState(
    val isLoading: Boolean = false,
    val hasCompletedRefresh: Boolean = false,
    val refreshFailed: Boolean = false,
)

/** 喝水记录卡界面状态；stats 由快照与当前筛选即时推导。 */
data class PenguinLifeWaterCardUiState(
    val isLoggedIn: Boolean = false,
    val filterLabel: String = FILTER_ALL_LABEL,
    val stats: PenguinLifeWaterHomeStats? = null,
    val isLoading: Boolean = false,
    val hasCompletedRefresh: Boolean = false,
    val refreshFailed: Boolean = false,
)

/**
 * 喝水记录卡：进入首页刷新一次（登录态）；筛选切换只在本地重算，不重新请求；
 * 网络未就绪时静默等待后自动发起。
 */
@HiltViewModel
class PenguinLifeWaterCardViewModel
    @Inject
    constructor(
        private val waterRepository: PenguinLifeWaterRepository,
        private val localSessionStore: PenguinLifeLocalSessionStore,
        private val filterStore: PenguinLifeWaterFilterStore,
        networkWatcher: NetworkWatcher,
    ) : ViewModel() {
        private val filterGoodsId = MutableStateFlow<String?>(null)
        private val refreshState = MutableStateFlow(PenguinLifeWaterRefreshState())
        private val refreshExecutor = RefreshExecutor(networkWatcher, log)
        private var sessionGeneration = 0L

        /** 筛选循环设备清单（开发期配置；不含 28-2左）。 */
        private val filterDevices: List<PenguinLifeDevice> = PenguinLifeWaterFilterDevices.ALL

        /** 卡片状态流。 */
        val uiState: StateFlow<PenguinLifeWaterCardUiState> =
            combine(
                filterGoodsId,
                waterRepository.ordersSnapshot,
                refreshState,
                localSessionStore.session,
            ) { filter, snapshot, refresh, session ->
                val stats =
                    snapshot?.let { item ->
                        aggregateWaterStats(
                            orders =
                                if (filter == null) {
                                    item.orders
                                } else {
                                    item.orders.filter { order -> order.goodsId == filter }
                                },
                            boundaries = item.boundaries,
                        )
                    }
                PenguinLifeWaterCardUiState(
                    isLoggedIn = session.isLoggedIn,
                    filterLabel = waterFilterLabel(filter),
                    stats = stats,
                    isLoading = refresh.isLoading,
                    hasCompletedRefresh = refresh.hasCompletedRefresh,
                    refreshFailed = refresh.refreshFailed,
                )
            }.stateIn(
                scope = viewModelScope,
                started = SharingStarted.Eagerly,
                initialValue = PenguinLifeWaterCardUiState(),
            )

        init {
            viewModelScope.launch {
                filterGoodsId.value =
                    try {
                        filterStore.filterGoodsId.first()
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: IOException) {
                        OperationTrace.event(
                            logger = log,
                            action = "storage-read",
                            category = "database",
                            outcome = "failure",
                            message = "water filter read failed",
                            error,
                        )
                        null
                    }
            }
            viewModelScope.launch {
                // 首条发射即视为跃迁：冷启动已登录时触发首刷。
                var loggedIn = false
                localSessionStore.session.collect { session ->
                    val wasLoggedIn = loggedIn
                    loggedIn = session.isLoggedIn
                    sessionGeneration += 1
                    if (!wasLoggedIn && loggedIn) {
                        refresh(reason = "login")
                    }
                    if (!loggedIn) {
                        refreshState.value =
                            PenguinLifeWaterRefreshState(
                                isLoading = refreshState.value.isLoading,
                            )
                        waterRepository.resetOrdersSnapshot()
                    }
                }
            }
        }

        /** 点击卡片循环设备筛选（筛选清单反向：全部 → 右 → 中 → 全部）。 */
        fun cycleFilter() {
            val next = nextWaterFilterGoodsId(filterGoodsId.value, filterDevices)
            filterGoodsId.value = next
            viewModelScope.launch {
                OperationTrace.run(log, "water-filter-cycle") {
                    filterStore.setFilterGoodsId(next)
                    success("water filter changed to {}", next ?: FILTER_ALL_LABEL)
                }
            }
        }

        /** 回前台 / 下拉刷新（登录态）；reason 进入刷新执行器日志。 */
        fun refreshOnEntry(reason: String = "entry") {
            if (localSessionStore.session.value.isLoggedIn) {
                refresh(reason = reason)
            }
        }

        private fun refresh(reason: String) {
            val scope = sessionGeneration
            viewModelScope.launch {
                refreshExecutor.run(reason = reason, scope = scope) {
                    refreshOnce()
                }
            }
        }

        private fun isCurrentSession(
            generation: Long,
            token: String,
        ): Boolean {
            val current = localSessionStore.session.value
            return generation == sessionGeneration && current.isLoggedIn && current.token == token
        }

        private suspend fun refreshOnce(): Result<Unit> =
            OperationTrace.run(log, "water-stats-refresh") {
                val generation = sessionGeneration
                val token = localSessionStore.session.value.token
                if (!isCurrentSession(generation, token)) {
                    throw CancellationException("session changed")
                }
                refreshState.value = PenguinLifeWaterRefreshState(isLoading = true)
                try {
                    val result =
                        waterRepository.refreshWaterOrders(
                            isCurrent = { isCurrentSession(generation, token) },
                        )
                    if (!isCurrentSession(generation, token)) {
                        throw CancellationException("session changed")
                    }
                    result.fold(
                        onSuccess = {
                            refreshState.value =
                                PenguinLifeWaterRefreshState(hasCompletedRefresh = true)
                            success("water stats refreshed")
                        },
                        onFailure = { error ->
                            // 失败清旧快照：卡片以「—」呈现，不保留过期统计。
                            waterRepository.resetOrdersSnapshot()
                            refreshState.value =
                                PenguinLifeWaterRefreshState(
                                    hasCompletedRefresh = true,
                                    refreshFailed = true,
                                )
                            failure(error, "water stats refresh failed")
                        },
                    )
                    result.map { }
                } finally {
                    if (isCurrentSession(generation, token) && refreshState.value.isLoading) {
                        refreshState.value = refreshState.value.copy(isLoading = false)
                    }
                }
            }

        private fun waterFilterLabel(filterGoodsId: String?): String =
            filterDevices
                .firstOrNull { device -> device.goodsId == filterGoodsId }
                ?.name
                ?: FILTER_ALL_LABEL
    }
