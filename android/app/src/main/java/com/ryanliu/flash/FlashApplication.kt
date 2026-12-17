package com.ryanliu.flash

import android.app.Application
import android.content.Context
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.ryanliu.flash.core.logging.OperationTrace
import com.ryanliu.flash.core.network.NetworkWatcher
import com.ryanliu.flash.penguinlife.session.PenguinLifeLocalSessionStore
import com.ryanliu.flash.shower.home.ShowerAppForegroundWatcher
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("FlashApplication")

private val appVersion = "${BuildConfig.VERSION_NAME}+${BuildConfig.VERSION_CODE}"

/**
 * 应用入口：挂载 Hilt 依赖容器，初始化本地文件日志，并在进程启动时完成本地会话水合。
 */
@HiltAndroidApp
class FlashApplication : Application() {
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        // 在 Hilt 注入与任何 Logger 初始化之前提供文件目录；文件写入、轮转与保留由 logback.xml 配置。
        System.setProperty(LOG_DIR_PROPERTY, base.filesDir.absolutePath)
        // 提前初始化日志后端：首个业务事件若触发初始化，初始化会重置 MDC，导致该事件丢失 trace 字段。
        LoggerFactory.getLogger("FlashApplication")
    }

    override fun onCreate() {
        super.onCreate()
        installCrashLogger()
        ProcessLifecycleOwner.get().lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onStart(owner: LifecycleOwner) {
                    OperationTrace.event(
                        logger = log,
                        action = "app-foreground",
                        category = "process",
                        outcome = null,
                        message = "app entered foreground",
                    )
                }

                override fun onStop(owner: LifecycleOwner) {
                    OperationTrace.event(
                        logger = log,
                        action = "app-background",
                        category = "process",
                        outcome = null,
                        message = "app entered background",
                    )
                }
            },
        )
        OperationTrace.event(
            logger = log,
            action = "app-start",
            category = "process",
            outcome = "success",
            fields = mapOf("service.version" to appVersion),
            message = "flash app started",
        )
    }

    /** 未捕获异常先落本地日志再交给平台默认处理器，保留系统原有的崩溃退出行为。 */
    private fun installCrashLogger() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            OperationTrace.event(
                logger = log,
                action = "app-crash",
                category = "process",
                outcome = "failure",
                message = "uncaught exception on thread {}",
                thread.name,
                error,
            )
            previous?.uncaughtException(thread, error)
        }
    }

    /** 注入即触发 DataStore → 内存会话的异步水合；HTTP 首请求经 Holder 水合门控等待。 */
    @Inject
    lateinit var localSessionStore: PenguinLifeLocalSessionStore

    /** 注入即注册前后台与网络回调，驱动浴室 WSS 会话。 */
    @Inject
    lateinit var showerAppForegroundWatcher: ShowerAppForegroundWatcher

    /** 注入即注册全局网络回调：默认网络状态经实时查询校准发布，驱动主页卡片与浴室自愈。 */
    @Inject
    lateinit var networkWatcher: NetworkWatcher

    private companion object {
        const val LOG_DIR_PROPERTY = "LOG_DIR"
    }
}
