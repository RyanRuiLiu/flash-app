package com.ryanliu.flash.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ryanliu.flash.penguinlife.session.PenguinLifeSession
import com.ryanliu.flash.penguinlife.session.PenguinLifeSessionHolder
import com.ryanliu.flash.penguinlife.session.PenguinLifeSessionRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** 设置页胖乖生活分区的界面状态。 */
data class PenguinLifeSettingsUiState(
    val session: PenguinLifeSession = PenguinLifeSession(),
    val sendCodeCooldownSeconds: Int = 0,
    val isLoading: Boolean = false,
    val userMessage: String? = null,
    val isLogoutConfirmVisible: Boolean = false,
) {
    val isLoggedIn: Boolean
        get() = session.isLoggedIn
}

/**
 * 设置页胖乖生活分区：仅读本地会话，进入页面零网络请求；
 * 网络只发生在用户主动操作（登录 / Token 导入 / 退出登录）时。
 */
@HiltViewModel
class PenguinLifeSettingsViewModel
    @Inject
    constructor(
        private val sessionRepository: PenguinLifeSessionRepository,
        private val sessionHolder: PenguinLifeSessionHolder,
    ) : ViewModel() {
        private val _uiState =
            MutableStateFlow(PenguinLifeSettingsUiState(session = sessionHolder.session))
        val uiState: StateFlow<PenguinLifeSettingsUiState> = _uiState.asStateFlow()

        private var cooldownJob: Job? = null

        /**
         * 发送登录验证码并开始 60 秒冷却。
         */
        fun sendLoginCode(phone: String) {
            if (phone.isBlank()) {
                _uiState.update { it.copy(userMessage = "请输入手机号") }
                return
            }
            viewModelScope.launch {
                setLoading(true)
                sessionRepository
                    .sendLoginCode(phone)
                    .fold(
                        onSuccess = { startCooldown() },
                        onFailure = { error ->
                            _uiState.update { it.copy(userMessage = error.userFacingMessage()) }
                        },
                    )
                setLoading(false)
            }
        }

        /**
         * 短信验证码登录；成功后同步本地会话状态。
         */
        fun login(
            phone: String,
            verify: String,
        ) {
            if (phone.isBlank() || verify.isBlank()) {
                _uiState.update { it.copy(userMessage = "请输入手机号与验证码") }
                return
            }
            viewModelScope.launch {
                setLoading(true)
                sessionRepository
                    .login(phone, verify)
                    .fold(
                        onSuccess = {
                            _uiState.update { it.copy(session = sessionHolder.session) }
                        },
                        onFailure = { error ->
                            _uiState.update { it.copy(userMessage = error.userFacingMessage()) }
                        },
                    )
                setLoading(false)
            }
        }

        /**
         * 导入既有 token 登录；成功后同步本地会话状态。
         */
        fun importToken(token: String) {
            if (token.isBlank()) {
                _uiState.update { it.copy(userMessage = "请输入 Token") }
                return
            }
            viewModelScope.launch {
                setLoading(true)
                sessionRepository
                    .importSession(token.trim())
                    .fold(
                        onSuccess = {
                            _uiState.update { it.copy(session = sessionHolder.session) }
                        },
                        onFailure = { error ->
                            _uiState.update { it.copy(userMessage = error.userFacingMessage()) }
                        },
                    )
                setLoading(false)
            }
        }

        /** 请求退出登录：弹出确认底部弹层。 */
        fun requestLogout() {
            _uiState.update { it.copy(isLogoutConfirmVisible = true) }
        }

        /** 取消退出登录。 */
        fun dismissLogout() {
            _uiState.update { it.copy(isLogoutConfirmVisible = false) }
        }

        /** 确认：注销服务端会话并清除本地。 */
        fun confirmLogout() {
            viewModelScope.launch {
                val releaseFailed = sessionRepository.logout().isFailure
                _uiState.value =
                    PenguinLifeSettingsUiState(
                        userMessage = if (releaseFailed) "网络异常（已清除本地登录信息）" else "已退出登录",
                    )
            }
        }

        /** 确认：仅清除本地登录信息。 */
        fun confirmClearLocalSession() {
            viewModelScope.launch {
                sessionRepository.clearLocalSession()
                _uiState.value = PenguinLifeSettingsUiState(userMessage = "已清除本地登录信息")
            }
        }

        fun consumeUserMessage() {
            _uiState.update { it.copy(userMessage = null) }
        }

        /** 复制成功等瞬时提示，复用 Snackbar 通道。 */
        fun showMessage(message: String) {
            _uiState.update { it.copy(userMessage = message) }
        }

        private fun startCooldown() {
            cooldownJob?.cancel()
            cooldownJob =
                viewModelScope.launch {
                    for (remaining in COOLDOWN_SECONDS downTo 1) {
                        _uiState.update { it.copy(sendCodeCooldownSeconds = remaining) }
                        delay(COOLDOWN_TICK_MILLIS)
                    }
                    _uiState.update { it.copy(sendCodeCooldownSeconds = 0) }
                }
        }

        private fun setLoading(isLoading: Boolean) {
            _uiState.update { it.copy(isLoading = isLoading) }
        }

        private companion object {
            const val COOLDOWN_SECONDS = 60
            const val COOLDOWN_TICK_MILLIS = 1_000L
        }
    }

private fun MutableStateFlow<PenguinLifeSettingsUiState>.update(
    transform: (PenguinLifeSettingsUiState) -> PenguinLifeSettingsUiState,
) {
    value = transform(value)
}

private fun Throwable.userFacingMessage(): String =
    when (this) {
        is com.ryanliu.flash.penguinlife.remote.PenguinLifeError.NotLoggedIn -> "登录已失效，请重新登录"
        is com.ryanliu.flash.penguinlife.remote.PenguinLifeError.InvalidSmsCode -> "验证码错误"
        is com.ryanliu.flash.penguinlife.remote.PenguinLifeError.Business -> message ?: "操作失败"
        else -> "网络异常"
    }
