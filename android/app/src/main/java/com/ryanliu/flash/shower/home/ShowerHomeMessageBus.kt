package com.ryanliu.flash.shower.home

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/** 浴室主页用户消息总线（Toast 通道）。 */
@Singleton
class ShowerHomeMessageBus
    @Inject
    constructor() {
        private val messages =
            MutableSharedFlow<String>(extraBufferCapacity = MESSAGE_BUFFER)

        // 只读实例缓存为单例成员：asFlow() 恒返回同一实例，消费方以此为组合副作用
        // 键时重组不重启收集（重启间隙的无重放发射会丢失）。
        private val readonlyMessages = messages.asSharedFlow()

        /** 对外只读消息流。 */
        fun asFlow(): Flow<String> = readonlyMessages

        /** 发射一条主页用户消息；空白文案与缓冲满时静默丢弃。 */
        fun post(text: String) {
            val trimmed = text.trim()
            if (trimmed.isNotEmpty()) {
                messages.tryEmit(trimmed)
            }
        }

        private companion object {
            const val MESSAGE_BUFFER = 16
        }
    }
