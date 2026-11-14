package com.ryanliu.flash.shower.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ryanliu.flash.shower.data.ShowerRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.launch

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
        /** 下拉 / 回前台统一刷新入口。 */
        fun refresh() {
            viewModelScope.launch {
                refreshCoordinator.refresh()
            }
        }
    }
