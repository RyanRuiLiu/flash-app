package com.ryanliu.flash

import android.app.Application
import dagger.hilt.android.HiltAndroidApp

/**
 * 应用入口：挂载 Hilt 依赖容器。
 */
@HiltAndroidApp
class FlashApplication : Application()
