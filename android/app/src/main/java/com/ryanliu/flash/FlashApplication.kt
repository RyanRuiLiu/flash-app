package com.ryanliu.flash

import android.app.Application
import com.ryanliu.flash.penguinlife.session.PenguinLifeLocalSessionStore
import com.ryanliu.flash.shower.home.ShowerAppForegroundWatcher
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

/**
 * 应用入口：挂载 Hilt 依赖容器，并在进程启动时完成本地会话水合。
 */
@HiltAndroidApp
class FlashApplication : Application() {
    /** 注入即触发 DataStore → 内存会话的水合（runBlocking，进程级一次）。 */
    @Inject
    lateinit var localSessionStore: PenguinLifeLocalSessionStore

    /** 注入即注册前后台与网络回调，驱动浴室 WSS 会话。 */
    @Inject
    lateinit var showerAppForegroundWatcher: ShowerAppForegroundWatcher
}
