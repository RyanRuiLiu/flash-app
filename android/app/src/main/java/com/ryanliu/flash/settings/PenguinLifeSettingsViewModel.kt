package com.ryanliu.flash.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ryanliu.flash.penguinlife.data.PenguinLifeAccountInfo
import com.ryanliu.flash.penguinlife.data.PenguinLifeAccountRepository
import com.ryanliu.flash.penguinlife.remote.PenguinLifeError
import com.ryanliu.flash.penguinlife.session.PenguinLifeSession
import com.ryanliu.flash.penguinlife.session.PenguinLifeSessionHolder
import com.ryanliu.flash.penguinlife.session.PenguinLifeSessionProbeResult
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
    val accountInfo: PenguinLifeAccountInfo? = null,
    val sendCodeCooldownSeconds: Int = 0,
    val isLoading: Boolean = false,
    val userMessage: String? = null,
) {
    val isLoggedIn: Boolean
        get() = session.isLoggedIn
}

/**
 * 设置页胖乖生活分区：登录（短信验证码）、会话探测、账户展示与退出登录。
 */
@HiltViewModel
class PenguinLifeSettingsViewModel
    @Inject
    constructor(
        private val sessionRepository: PenguinLifeSessionRepository,
        private val accountRepository: PenguinLifeAccountRepository,
        private val sessionHolder: PenguinLifeSessionHolder,
    ) : ViewModel() {
        private val _uiState =
            MutableStateFlow(PenguinLifeSettingsUiState(session = sessionHolder.session))
        val uiState: StateFlow<PenguinLifeSettingsUiState> = _uiState.asStateFlow()

        private var cooldownJob: Job? = null

        init {
            probeSession()
        }

        /**
         * 发送登录验证码并开始 60 秒冷却。
         */
        fun sendLoginCode(phone: String) {
            if (phone.isBlank()) {
                _uiState.update { it.copy(userMessage = "请输入手机号") }
                return
            }
            viewModelScope.launch {
                sessionRepository
                    .sendLoginCode(phone)
                    .fold(
                        onSuccess = { startCooldown() },
                        onFailure = { error ->
                            _uiState.update { it.copy(userMessage = error.userFacingMessage()) }
                        },
                    )
            }
        }

        /**
         * 短信验证码登录；成功后拉取账户信息。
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
                            refreshAccountInfo()
                        },
                        onFailure = { error ->
                            _uiState.update { it.copy(userMessage = error.userFacingMessage()) }
                        },
                    )
                setLoading(false)
            }
        }

        /**
         * 导入既有 token 登录；成功后同步会话状态并拉取账户信息。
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
                            refreshAccountInfo()
                        },
                        onFailure = { error ->
                            _uiState.update { it.copy(userMessage = error.userFacingMessage()) }
                        },
                    )
                setLoading(false)
            }
        }

        /**
         * 退出登录。
         */
        fun logout() {
            viewModelScope.launch {
                sessionRepository.logout()
                _uiState.value = PenguinLifeSettingsUiState()
            }
        }

        /**
         * 拉取账户信息；token 失效时清会话并回到未登录态。
         */
        fun refreshAccountInfo() {
            viewModelScope.launch {
                setLoading(true)
                accountRepository
                    .fetchAccountInfo()
                    .fold(
                        onSuccess = { info ->
                            _uiState.update { it.copy(accountInfo = info, userMessage = null) }
                        },
                        onFailure = { error ->
                            if (error is PenguinLifeError.NotLoggedIn) {
                                sessionRepository.probeSession()
                                _uiState.update { PenguinLifeSettingsUiState() }
                            } else {
                                _uiState.update { it.copy(userMessage = error.userFacingMessage()) }
                            }
                        },
                    )
                setLoading(false)
            }
        }

        fun consumeUserMessage() {
            _uiState.update { it.copy(userMessage = null) }
        }

        /** 复制成功等瞬时提示，复用 Snackbar 通道。 */
        fun showMessage(message: String) {
            _uiState.update { it.copy(userMessage = message) }
        }

        private fun probeSession() {
            viewModelScope.launch {
                if (sessionRepository.probeSession() == PenguinLifeSessionProbeResult.VALID &&
                    _uiState.value.isLoggedIn
                ) {
                    refreshAccountInfo()
                }
            }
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
        is PenguinLifeError.NotLoggedIn -> "登录已失效，请重新登录"
        is PenguinLifeError.InvalidSmsCode -> "验证码错误"
        is PenguinLifeError.Business -> message ?: "操作失败"
        else -> "网络异常"
    }
