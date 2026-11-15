package com.ryanliu.flash.penguinlife

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ryanliu.flash.penguinlife.data.PenguinLifeDevice
import com.ryanliu.flash.penguinlife.data.PenguinLifeWaterFilterDevices
import com.ryanliu.flash.penguinlife.data.PenguinLifeWaterFilterStore
import com.ryanliu.flash.penguinlife.data.PenguinLifeWaterHomeStats
import com.ryanliu.flash.penguinlife.data.PenguinLifeWaterRepository
import com.ryanliu.flash.penguinlife.data.aggregateWaterStats
import com.ryanliu.flash.penguinlife.data.nextWaterFilterGoodsId
import com.ryanliu.flash.penguinlife.data.penguinLifeUserMessage
import com.ryanliu.flash.penguinlife.session.PenguinLifeLocalSessionStore
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.IOException
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import timber.log.Timber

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
 * 喝水记录卡：进入首页刷新一次（登录态）；筛选切换只在本地重算，不重新请求。
 */
@HiltViewModel
class PenguinLifeWaterCardViewModel
    @Inject
    constructor(
        private val waterRepository: PenguinLifeWaterRepository,
        private val localSessionStore: PenguinLifeLocalSessionStore,
        private val filterStore: PenguinLifeWaterFilterStore,
    ) : ViewModel() {
        private val filterGoodsId = MutableStateFlow<String?>(null)
        private val refreshState = MutableStateFlow(PenguinLifeWaterRefreshState())
        private var refreshJob: Job? = null
        private val _messages = MutableSharedFlow<String>(extraBufferCapacity = MESSAGE_BUFFER)

        /** 一次性用户消息（Toast 通道，不回放）。 */
        val messages: SharedFlow<String> = _messages.asSharedFlow()

        private fun showMessage(message: String) {
            _messages.tryEmit(message)
        }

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
                        Timber.w(error, "筛选偏好读取失败")
                        null
                    }
            }
            viewModelScope.launch {
                // 首条发射即视为跃迁：冷启动已登录时触发首刷。
                var loggedIn = false
                localSessionStore.session.collect { session ->
                    val wasLoggedIn = loggedIn
                    loggedIn = session.isLoggedIn
                    if (!wasLoggedIn && loggedIn) {
                        refresh()
                    }
                    if (!loggedIn) {
                        refreshState.value =
                            PenguinLifeWaterRefreshState(
                                isLoading = refreshState.value.isLoading,
                            )
                    }
                }
            }
        }

        /** 点击卡片循环设备筛选（筛选清单反向：全部 → 右 → 中 → 全部）。 */
        fun cycleFilter() {
            val next = nextWaterFilterGoodsId(filterGoodsId.value, filterDevices)
            filterGoodsId.value = next
            viewModelScope.launch {
                filterStore.setFilterGoodsId(next)
            }
        }

        /** 回前台 / 下拉刷新（登录态）；进行中时跳过本次触发。 */
        fun refreshOnEntry() {
            if (localSessionStore.session.value.isLoggedIn) {
                refresh()
            }
        }

        private fun refresh() {
            if (refreshJob?.isActive == true) {
                return
            }
            refreshJob =
                viewModelScope.launch {
                    refreshState.value = PenguinLifeWaterRefreshState(isLoading = true)
                    waterRepository
                        .refreshWaterOrders()
                        .fold(
                            onSuccess = {
                                refreshState.value =
                                    PenguinLifeWaterRefreshState(hasCompletedRefresh = true)
                            },
                            onFailure = { error ->
                                Timber.w(error, "喝水统计刷新失败")
                                showMessage(error.penguinLifeUserMessage())
                                refreshState.value =
                                    PenguinLifeWaterRefreshState(
                                        hasCompletedRefresh = true,
                                        refreshFailed = true,
                                    )
                            },
                        )
                }
        }

        private fun waterFilterLabel(filterGoodsId: String?): String =
            filterDevices
                .firstOrNull { device -> device.goodsId == filterGoodsId }
                ?.name
                ?: FILTER_ALL_LABEL

        private companion object {
            const val MESSAGE_BUFFER = 8
        }
    }
