package com.ryanliu.flash.xinghuo

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ryanliu.flash.core.logging.OperationTrace
import com.ryanliu.flash.xinghuo.core.XinghuoSession
import com.ryanliu.flash.xinghuo.data.XinghuoRepository
import com.ryanliu.flash.xinghuo.data.xinghuoUserMessage
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.IOException
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("XinghuoSettingsViewModel")

/** 设置页星火助手分区的界面状态。 */
data class XinghuoSettingsUiState(
    val enabled: Boolean = false,
    val session: XinghuoSession = XinghuoSession(),
    val accountInput: String = "",
    val passwordInput: String = "",
    val isLoggingIn: Boolean = false,
) {
    val isLoggedIn: Boolean
        get() = session.isLoggedIn
}

/**
 * 设置页星火助手分区：仅读本地配置与会话，进入页面零网络请求；
 * 登录与退出只作用于本分区控件。
 */
@HiltViewModel
class XinghuoSettingsViewModel
    @Inject
    constructor(
        private val repository: XinghuoRepository,
    ) : ViewModel() {
        private val draft = MutableStateFlow(XinghuoDraft())
        private val _messages = MutableSharedFlow<String>(extraBufferCapacity = MESSAGE_BUFFER)

        /** 一次性用户消息（Toast 通道，不回放）。 */
        val messages: SharedFlow<String> = _messages.asSharedFlow()

        /** 复制成功等瞬时提示，复用 Toast 通道。 */
        fun showMessage(message: String) {
            _messages.tryEmit(message)
        }

        /** 设置分区 UI 状态。 */
        val uiState: StateFlow<XinghuoSettingsUiState> =
            combine(repository.settings, draft) { settings, form ->
                XinghuoSettingsUiState(
                    enabled = settings.enabled,
                    session = settings.session,
                    accountInput = form.accountInput,
                    passwordInput = form.passwordInput,
                    isLoggingIn = form.isLoggingIn,
                )
            }.stateIn(
                scope = viewModelScope,
                started = SharingStarted.Eagerly,
                initialValue = XinghuoSettingsUiState(),
            )

        /** 切换启用开关（持久化）。 */
        fun onEnabledChange(enabled: Boolean) {
            viewModelScope.launch {
                OperationTrace.run(log, "xinghuo-toggle") {
                    try {
                        repository.setEnabled(enabled)
                        success("xinghuo enabled set to {}", enabled)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: IOException) {
                        showMessage(ENABLE_SAVE_FAILED_MESSAGE)
                        failure(error, "xinghuo enable save failed")
                    }
                }
            }
        }

        /** 登录账号输入。 */
        fun onAccountChange(value: String) {
            draft.update { current -> current.copy(accountInput = value) }
        }

        /** 登录密码输入。 */
        fun onPasswordChange(value: String) {
            draft.update { current -> current.copy(passwordInput = value) }
        }

        /** 账密登录；成功后界面切换到已登录行。 */
        fun login() {
            val form = draft.value
            if (form.accountInput.isBlank() || form.passwordInput.isBlank() || form.isLoggingIn) {
                return
            }
            viewModelScope.launch {
                OperationTrace.run(log, "xinghuo-login") {
                    draft.update { current -> current.copy(isLoggingIn = true) }
                    repository
                        .login(form.accountInput, form.passwordInput)
                        .fold(
                            onSuccess = { success("xinghuo login completed") },
                            onFailure = { error ->
                                showMessage(error.xinghuoUserMessage())
                                failure(error, "xinghuo login failed")
                            },
                        )
                    draft.update { current -> current.copy(isLoggingIn = false) }
                }
            }
        }

        /** 退出登录：清除本地登录信息，登录表单清空。 */
        fun logout() {
            viewModelScope.launch {
                OperationTrace.run(log, "xinghuo-logout") {
                    try {
                        repository.logout()
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: IOException) {
                        showMessage(LOGOUT_FAILED_MESSAGE)
                        failure(error, "xinghuo logout failed")
                        return@run
                    }
                    showMessage(LOGOUT_MESSAGE)
                    draft.value = XinghuoDraft()
                    success("xinghuo logout completed")
                }
            }
        }

        /** 登录表单草稿（进程内输入，不落盘）。 */
        private data class XinghuoDraft(
            val accountInput: String = "",
            val passwordInput: String = "",
            val isLoggingIn: Boolean = false,
        )

        private companion object {
            const val ENABLE_SAVE_FAILED_MESSAGE = "设置保存失败，请重试"
            const val LOGOUT_MESSAGE = "已退出登录"
            const val LOGOUT_FAILED_MESSAGE = "退出登录失败，请重试"
            const val MESSAGE_BUFFER = 8
        }
    }
