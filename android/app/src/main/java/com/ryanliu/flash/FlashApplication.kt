package com.ryanliu.flash

import android.app.Application
import com.ryanliu.flash.core.network.NetworkWatcher
import com.ryanliu.flash.penguinlife.session.PenguinLifeLocalSessionStore
import com.ryanliu.flash.shower.home.ShowerAppForegroundWatcher
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject
import timber.log.Timber

/**
 * 应用入口：挂载 Hilt 依赖容器，装日志树，并在进程启动时完成本地会话水合。
 */
@HiltAndroidApp
class FlashApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // 仅 debug 构建装树（Timber 官方用法：release 不装树时全部日志调用为空操作）；
        // DebugTree 以调用方类名自动作 tag。
        if (BuildConfig.DEBUG) {
            Timber.plant(Timber.DebugTree())
        }
    }

    /** 注入即触发 DataStore → 内存会话的异步水合；HTTP 首请求经 Holder 水合门控等待。 */
    @Inject
    lateinit var localSessionStore: PenguinLifeLocalSessionStore

    /** 注入即注册前后台与网络回调，驱动浴室 WSS 会话。 */
    @Inject
    lateinit var showerAppForegroundWatcher: ShowerAppForegroundWatcher

    /** 注入即注册全局网络回调：丢失→恢复跃迁发布到 restored，驱动主页卡片与浴室自愈。 */
    @Inject
    lateinit var networkWatcher: NetworkWatcher
}
