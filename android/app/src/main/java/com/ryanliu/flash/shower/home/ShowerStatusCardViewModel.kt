package com.ryanliu.flash.shower.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ryanliu.flash.core.logging.OperationTrace
import com.ryanliu.flash.shower.data.ShowerHoldState
import com.ryanliu.flash.shower.data.ShowerRepository
import com.ryanliu.flash.shower.data.ShowerResumeOutcome
import com.ryanliu.flash.shower.data.showerFailureMessage
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("ShowerStatusCardViewModel")

/** 浴室状态主页卡 ViewModel：暴露仓库/命令协调器，收敛刷新入口。 */
@HiltViewModel
class ShowerStatusCardViewModel
    @Inject
    constructor(
        val repository: ShowerRepository,
        val commandCoordinator: ShowerSessionCommandCoordinator,
        val messageBus: ShowerHomeMessageBus,
        private val refreshCoordinator: ShowerStatusRefreshCoordinator,
    ) : ViewModel() {
        /** hold 切换进行中标志：防重入。 */
        private val holdToggleInFlight = MutableStateFlow(false)

        /** hold 现状刷新单飞：在途时复用同一请求。 */
        private var holdRefreshJob: Job? = null

        /** 下拉 / 回前台统一刷新入口：同时拉取延长服务现状。 */
        fun refresh() {
            viewModelScope.launch {
                refreshCoordinator.refresh()
            }
            refreshHold()
        }

        /** 下拉刷新等待状态引导与延长服务现状均结束。 */
        suspend fun refreshAwait() {
            coroutineScope {
                launch { refreshCoordinator.refresh() }
                launch { refreshHold().join() }
            }
        }

        private fun refreshHold(): Job {
            holdRefreshJob?.takeIf { it.isActive }?.let { return it }
            return viewModelScope
                .launch {
                    OperationTrace.run(log, "shower-hold-refresh") {
                        repository.refreshHoldStatus().fold(
                            onSuccess = { success("shower hold status refreshed") },
                            onFailure = { error ->
                                failure(error, "shower hold status refresh failed")
                            },
                        )
                    }
                }.also { holdRefreshJob = it }
        }

        /** 长按切换今晚延长服务：先查现状再决定登记或恢复；成功反馈由边框变化与文案承载。 */
        fun toggleHold() {
            if (!holdToggleInFlight.compareAndSet(false, true)) return
            viewModelScope.launch {
                try {
                    OperationTrace.run(log, "shower-hold-toggle") {
                        repository.refreshHoldStatus().fold(
                            onSuccess = { state ->
                                if (state == ShowerHoldState.NONE) {
                                    repository.setHold().fold(
                                        onSuccess = { next ->
                                            messageBus.post(enabledMessage(next))
                                            success("shower hold enabled")
                                        },
                                        onFailure = { error ->
                                            messageBus.post(showerFailureMessage(error))
                                            failure(error, "shower hold enable failed")
                                        },
                                    )
                                } else {
                                    repository.resumePower().fold(
                                        onSuccess = { outcome ->
                                            messageBus.post(resumedMessage(outcome))
                                            success("shower power plan resumed")
                                        },
                                        onFailure = { error ->
                                            messageBus.post(showerFailureMessage(error))
                                            failure(error, "shower power plan resume failed")
                                        },
                                    )
                                }
                            },
                            onFailure = { error ->
                                messageBus.post(showerFailureMessage(error))
                                failure(error, "shower hold status refresh failed")
                            },
                        )
                    }
                } finally {
                    holdToggleInFlight.value = false
                }
            }
        }

        private companion object {
            fun enabledMessage(state: ShowerHoldState): String =
                when (state) {
                    ShowerHoldState.PENDING -> "已预约今晚延长服务，将在触发窗内生效"
                    ShowerHoldState.ARMING -> "延长布防已写入，等待拨钟"
                    ShowerHoldState.APPLIED -> "已开启今晚延长服务"
                    ShowerHoldState.NONE -> "当前未开启今晚延长服务"
                }

            fun resumedMessage(outcome: ShowerResumeOutcome): String =
                when (outcome) {
                    ShowerResumeOutcome.RESUMED -> "已恢复常规电源计划"
                    ShowerResumeOutcome.CANCELLED -> "已取消今晚延长服务（尚未生效）"
                    ShowerResumeOutcome.NOT_HOLDING -> "当前不在延长中"
                }
        }
    }
