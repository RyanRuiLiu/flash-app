package com.ryanliu.flash.shower.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ryanliu.flash.shower.data.SHOWER_COMMAND_OK_MESSAGE
import com.ryanliu.flash.shower.data.ShowerRepository
import com.ryanliu.flash.shower.data.showerFailureMessage
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import timber.log.Timber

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

        /** 下拉 / 回前台统一刷新入口：同时拉取延长服务现状。 */
        fun refresh() {
            viewModelScope.launch {
                refreshCoordinator.refresh()
            }
            viewModelScope.launch {
                repository.refreshHoldStatus().onFailure { error ->
                    Timber.w(error, "延长服务状态刷新失败")
                }
            }
        }

        /** 长按切换今晚延长：先查现状再决定登记或恢复；成功反馈由边框变化承载。 */
        fun toggleHold() {
            if (!holdToggleInFlight.compareAndSet(false, true)) return
            viewModelScope.launch {
                try {
                    repository.refreshHoldStatus().fold(
                        onSuccess = { held ->
                            val action =
                                if (held) {
                                    repository.resumePower()
                                } else {
                                    repository.setHold()
                                }
                            action.fold(
                                onSuccess = {
                                    messageBus.post(
                                        if (held) HOLD_ENABLED_MESSAGE else HOLD_RESUMED_MESSAGE,
                                    )
                                },
                                onFailure = { error ->
                                    messageBus.post(showerFailureMessage(error))
                                },
                            )
                        },
                        onFailure = { error ->
                            messageBus.post(showerFailureMessage(error))
                        },
                    )
                } finally {
                    holdToggleInFlight.value = false
                }
            }
        }

        private companion object {
            const val HOLD_ENABLED_MESSAGE = "已开启今晚延长服务"
            const val HOLD_RESUMED_MESSAGE = "已恢复常规关机"
        }
    }
