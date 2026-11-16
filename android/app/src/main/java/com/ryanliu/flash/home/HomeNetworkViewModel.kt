package com.ryanliu.flash.home

import androidx.lifecycle.ViewModel
import com.ryanliu.flash.core.network.NetworkWatcher
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharedFlow

/** 首页网络恢复事件源：转发全局 NetworkWatcher 的丢失→恢复跃迁。 */
@HiltViewModel
class HomeNetworkViewModel
    @Inject
    constructor(
        networkWatcher: NetworkWatcher,
    ) : ViewModel() {
        /** 网络恢复事件；与下拉/回前台合并进同一刷新扇出。 */
        val restored: SharedFlow<Unit> = networkWatcher.restored
    }
