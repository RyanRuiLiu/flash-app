package com.ryanliu.flash.shower.home

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.ryanliu.flash.shower.data.source.remote.ShowerLiveDataSource
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/** 前后台切换与网络恢复驱动 WSS 会话；进程注入即生效。 */
@Singleton
class ShowerAppForegroundWatcher
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val liveDataSource: ShowerLiveDataSource,
    ) {
        init {
            ProcessLifecycleOwner.get().lifecycle.addObserver(
                object : DefaultLifecycleObserver {
                    override fun onStart(owner: LifecycleOwner) {
                        liveDataSource.setAppForeground(foreground = true)
                    }

                    override fun onStop(owner: LifecycleOwner) {
                        liveDataSource.setAppForeground(foreground = false)
                    }
                },
            )
            registerNetworkCallback()
        }

        private fun registerNetworkCallback() {
            val manager = context.getSystemService(ConnectivityManager::class.java) ?: return
            manager.registerDefaultNetworkCallback(
                object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) {
                        liveDataSource.onNetworkAvailable()
                    }
                },
            )
        }
    }
