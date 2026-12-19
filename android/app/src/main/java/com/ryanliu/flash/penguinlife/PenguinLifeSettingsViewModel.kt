package com.ryanliu.flash.penguinlife

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ryanliu.flash.core.logging.OperationTrace
import com.ryanliu.flash.penguinlife.core.PenguinLifeSession
import com.ryanliu.flash.penguinlife.core.PenguinLifeSessionHolder
import com.ryanliu.flash.penguinlife.data.PenguinLifeDevicePreferences
import com.ryanliu.flash.penguinlife.data.PenguinLifeWaterRepository
import com.ryanliu.flash.penguinlife.data.penguinLifeUserMessage
import com.ryanliu.flash.penguinlife.session.PenguinLifeSessionRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.IOException
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("PenguinLifeSettingsViewModel")

/** 设置页胖乖生活分区的界面状态。 */
data class PenguinLifeSettingsUiState(
    val session: PenguinLifeSession = PenguinLifeSession(),
    val sendCodeCooldownSeconds: Int = 0,
    val isSendingCode: Boolean = false,
    val isLoggingIn: Boolean = false,
    val isImporting: Boolean = false,
    val isLogoutConfirmVisible: Boolean = false,
    val phoneInput: String = "",
    val verifyInput: String = "",
    val tokenInput: String = "",
) {
    val isLoggedIn: Boolean
        get() = session.isLoggedIn
}

/**
 * 设置页胖乖生活分区：仅读本地会话，进入页面零网络请求；
 * 每个异步操作只作用于自己的控件，互不阻塞。
 */
@HiltViewModel
@Suppress("TooManyFunctions")
class PenguinLifeSettingsViewModel
    @Inject
    constructor(
        private val sessionRepository: PenguinLifeSessionRepository,
        private val waterRepository: PenguinLifeWaterRepository,
        private val sessionHolder: PenguinLifeSessionHolder,
        private val devicePreferences: PenguinLifeDevicePreferences,
    ) : ViewModel() {
        private val _uiState =
            MutableStateFlow(PenguinLifeSettingsUiState(session = sessionHolder.session))
        val uiState: StateFlow<PenguinLifeSettingsUiState> = _uiState.asStateFlow()

        private val _messages = MutableSharedFlow<String>(extraBufferCapacity = MESSAGE_BUFFER)

        /** 一次性用户消息（Toast 通道，不回放）。 */
        val messages: SharedFlow<String> = _messages.asSharedFlow()

        /** 使用积分抵扣开关（设备开阀 promotions 第三项取值）。 */
        val usePointsDiscount: StateFlow<Boolean> =
            devicePreferences.usePointsDiscount.stateIn(
                scope = viewModelScope,
                started = SharingStarted.Eagerly,
                initialValue = false,
            )

        /** 切换积分抵扣开关。 */
        fun setUsePointsDiscount(value: Boolean) {
            viewModelScope.launch {
                OperationTrace.run(log, "penguinlife-points-toggle") {
                    try {
                        devicePreferences.setUsePointsDiscount(value)
                        success("points discount set to {}", value)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: IOException) {
                        showMessage("设置保存失败，请重试")
                        failure(error, "points discount save failed")
                    }
                }
            }
        }

        private var cooldownJob: Job? = null

        /** 发送登录验证码并开始 60 秒冷却；仅作用于发送按钮。 */
        fun sendLoginCode() {
            val state = _uiState.value
            if (state.isSendingCode || state.sendCodeCooldownSeconds > 0) {
                return
            }
            val phone = state.phoneInput
            if (phone.isBlank()) {
                showMessage("请输入手机号")
                return
            }
            _uiState.update { it.copy(isSendingCode = true) }
            viewModelScope.launch {
                OperationTrace.run(log, "penguinlife-send-code") {
                    try {
                        sessionRepository
                            .sendLoginCode(phone)
                            .fold(
                                onSuccess = {
                                    startCooldown()
                                    success("login code sent")
                                },
                                onFailure = { error ->
                                    if (error is CancellationException) {
                                        throw error
                                    }
                                    showMessage(error.penguinLifeUserMessage())
                                    failure(error, "send login code failed")
                                },
                            )
                    } finally {
                        _uiState.update { it.copy(isSendingCode = false) }
                    }
                }
            }
        }

        /** 短信验证码登录；成功后同步本地会话状态。 */
        fun login() {
            if (_uiState.value.isLoggingIn) {
                return
            }
            val phone = _uiState.value.phoneInput
            val verify = _uiState.value.verifyInput
            if (phone.isBlank() || verify.isBlank()) {
                showMessage("请输入手机号与验证码")
                return
            }
            _uiState.update { it.copy(isLoggingIn = true) }
            viewModelScope.launch {
                OperationTrace.run(log, "penguinlife-login") {
                    try {
                        sessionRepository
                            .login(phone, verify)
                            .fold(
                                onSuccess = {
                                    _uiState.update {
                                        it.copy(
                                            session = sessionHolder.session,
                                            verifyInput = "",
                                        )
                                    }
                                    success("login completed")
                                },
                                onFailure = { error ->
                                    if (error is CancellationException) {
                                        throw error
                                    }
                                    showMessage(error.penguinLifeUserMessage())
                                    failure(error, "login failed")
                                },
                            )
                    } finally {
                        _uiState.update { it.copy(isLoggingIn = false) }
                    }
                }
            }
        }

        /** 导入既有 token 登录；成功后同步本地会话状态。 */
        fun importToken() {
            if (_uiState.value.isImporting) {
                return
            }
            val token = _uiState.value.tokenInput
            if (token.isBlank()) {
                showMessage("请输入 Token")
                return
            }
            _uiState.update { it.copy(isImporting = true) }
            viewModelScope.launch {
                OperationTrace.run(log, "penguinlife-import-token") {
                    try {
                        sessionRepository
                            .importSession(token.trim())
                            .fold(
                                onSuccess = {
                                    _uiState.update { it.copy(session = sessionHolder.session) }
                                    success("token imported")
                                },
                                onFailure = { error ->
                                    if (error is CancellationException) {
                                        throw error
                                    }
                                    showMessage(error.penguinLifeUserMessage())
                                    failure(error, "token import failed")
                                },
                            )
                    } finally {
                        _uiState.update { it.copy(isImporting = false) }
                    }
                }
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

        /** 确认：注销服务端会话并清除本地；token 已作废，登录输入清空。 */
        fun confirmLogout() {
            // 退出确认即取消验证码冷却任务，避免旧冷却在新会话重建后继续滴答。
            cooldownJob?.cancel()
            cooldownJob = null
            _uiState.update {
                it.copy(isLogoutConfirmVisible = false, sendCodeCooldownSeconds = 0)
            }
            viewModelScope.launch {
                OperationTrace.run(log, "penguinlife-logout") {
                    val releaseError =
                        sessionRepository
                            .logout()
                            .onFailure { error ->
                                OperationTrace.subEvent(
                                    log,
                                    "penguinlife-logout-release",
                                    "failure",
                                    "server logout failed: {}",
                                    error.message,
                                )
                            }.exceptionOrNull()
                    try {
                        waterRepository.clearCaches()
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: IOException) {
                        OperationTrace.subEvent(
                            log,
                            "penguinlife-cache-clear",
                            "failure",
                            "logout cache clear failed: {}",
                            error.message,
                        )
                    }
                    showMessage(
                        if (releaseError != null) {
                            releaseError.penguinLifeUserMessage() + "，已清除本地登录信息"
                        } else {
                            "已退出登录"
                        },
                    )
                    _uiState.value = PenguinLifeSettingsUiState()
                    success("logout completed")
                }
            }
        }

        /** 确认：仅清除本地登录信息；服务端 token 仍有效，Token 登录框预填原 token。 */
        fun confirmClearLocalSession() {
            // 清除本地会话同样取消验证码冷却任务，避免旧倒计时写入新状态。
            cooldownJob?.cancel()
            cooldownJob = null
            _uiState.update {
                it.copy(isLogoutConfirmVisible = false, sendCodeCooldownSeconds = 0)
            }
            viewModelScope.launch {
                OperationTrace.run(log, "penguinlife-clear-session") {
                    val token = _uiState.value.session.token
                    try {
                        sessionRepository.clearLocalSession()
                        waterRepository.clearCaches()
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: IOException) {
                        showMessage("清除失败，请重试")
                        failure(error, "local session clear failed")
                        return@run
                    }
                    showMessage("已清除本地登录信息")
                    _uiState.value = PenguinLifeSettingsUiState(tokenInput = token)
                    success("local session cleared")
                }
            }
        }

        /** 复制成功等瞬时提示，复用 Toast 通道。 */
        fun showMessage(message: String) {
            _messages.tryEmit(message)
        }

        /** 登录表单字段输入。 */
        fun onLoginFieldChange(
            field: PenguinLifeLoginField,
            value: String,
        ) {
            when (field) {
                PenguinLifeLoginField.PHONE -> {
                    _uiState.update { it.copy(phoneInput = filterAsciiDigits(value)) }
                }

                PenguinLifeLoginField.VERIFY -> {
                    _uiState.update { it.copy(verifyInput = filterAsciiDigits(value)) }
                }

                PenguinLifeLoginField.TOKEN -> {
                    _uiState.update { it.copy(tokenInput = value) }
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

        private companion object {
            const val COOLDOWN_SECONDS = 60
            const val COOLDOWN_TICK_MILLIS = 1_000L
            const val MESSAGE_BUFFER = 8
        }
    }

private fun MutableStateFlow<PenguinLifeSettingsUiState>.update(
    transform: (PenguinLifeSettingsUiState) -> PenguinLifeSettingsUiState,
) {
    value = transform(value)
}

internal fun filterAsciiDigits(value: String): String = value.filter { ch -> ch in '0'..'9' }

/** 登录表单字段标识。 */
enum class PenguinLifeLoginField {
    PHONE,
    VERIFY,
    TOKEN,
}
