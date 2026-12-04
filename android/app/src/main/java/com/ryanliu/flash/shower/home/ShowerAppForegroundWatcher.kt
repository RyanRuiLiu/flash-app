package com.ryanliu.flash.shower.home

import android.net.Network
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

/** 前后台切换驱动 WSS 会话；默认网络变更经全局 NetworkWatcher 转发。进程注入即生效。 */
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
                // 默认网络对象变更即传输路径变更：以当前值作基线，变更后转发重建。
                var previous: Network? = networkWatcher.defaultNetwork.value
                networkWatcher.defaultNetwork.collect { current ->
                    if (current != null && current != previous) {
                        repository.onDefaultNetworkChanged()
                    }
                    previous = current
                }
            }
        }
    }
