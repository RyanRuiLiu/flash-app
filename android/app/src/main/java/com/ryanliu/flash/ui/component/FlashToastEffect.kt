package com.ryanliu.flash.ui.component

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.ryanliu.flash.core.logging.OperationTrace
import kotlinx.coroutines.flow.Flow
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("FlashToastEffect")

/**
 * Toast 通道：流中每条消息弹出一次；空白文案已由发射方过滤。
 *
 * 只在 RESUMED 时收集：多 Activity 实例或退到后台的页面不重复弹同一条消息。
 */
@Composable
fun FlashToastEffect(messages: Flow<String>) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(messages, lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            messages.collect { message ->
                OperationTrace.event(log, "user-message", "process", null, "{}", message)
                Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            }
        }
    }
}
