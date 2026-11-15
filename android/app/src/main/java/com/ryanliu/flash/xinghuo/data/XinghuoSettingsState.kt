package com.ryanliu.flash.xinghuo.data

import com.ryanliu.flash.xinghuo.core.XinghuoSession

/** 星火助手本地配置与会话的合并状态（设置界面的共享事实）。 */
data class XinghuoSettingsState(
    val enabled: Boolean = false,
    val session: XinghuoSession = XinghuoSession(),
)
