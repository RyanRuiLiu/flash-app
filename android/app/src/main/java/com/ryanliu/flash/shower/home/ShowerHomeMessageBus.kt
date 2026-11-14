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

        /** 对外只读消息流。 */
        fun asFlow(): Flow<String> = messages.asSharedFlow()

        /** 发射一条主页用户消息；空白文案与缓冲满时静默丢弃。 */
        fun post(text: String) {
            val trimmed = text.trim()
            if (trimmed.isNotEmpty()) {
                messages.tryEmit(trimmed)
            }
        }

        /** 发射服务端命令结果文案；terminalMessage 为空时回落 fallback。 */
        fun postServerEnvelope(
            snackbarText: String,
            fallback: String,
        ) {
            post(snackbarText.ifEmpty { fallback })
        }

        private companion object {
            const val MESSAGE_BUFFER = 16
        }
    }
