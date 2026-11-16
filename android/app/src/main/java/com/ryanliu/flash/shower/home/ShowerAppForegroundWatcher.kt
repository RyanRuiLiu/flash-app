package com.ryanliu.flash.shower.home

import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.ryanliu.flash.core.network.NetworkWatcher
import com.ryanliu.flash.shower.data.ShowerRepository
import com.ryanliu.flash.shower.di.ShowerCoroutineScope
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** 前后台切换驱动 WSS 会话；网络恢复经全局 NetworkWatcher 转发。进程注入即生效。 */
@Singleton
class ShowerAppForegroundWatcher
    @Inject
    constructor(
        private val repository: ShowerRepository,
        networkWatcher: NetworkWatcher,
        @ShowerCoroutineScope scope: CoroutineScope,
    ) {
        init {
            ProcessLifecycleOwner.get().lifecycle.addObserver(
                object : DefaultLifecycleObserver {
                    override fun onStart(owner: LifecycleOwner) {
                        repository.setAppForeground(foreground = true)
                    }

                    override fun onStop(owner: LifecycleOwner) {
                        repository.setAppForeground(foreground = false)
                    }
                },
            )
            scope.launch {
                networkWatcher.restored.collect {
                    repository.onNetworkAvailable()
                }
            }
        }
    }
