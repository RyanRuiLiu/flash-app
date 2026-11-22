package com.ryanliu.flash.shower.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ryanliu.flash.shower.data.ShowerCredentialPair
import com.ryanliu.flash.shower.data.ShowerCredentials
import com.ryanliu.flash.shower.data.ShowerRepository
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
import timber.log.Timber

/** 单行账号输入：学号 + 密码。 */
data class ShowerPairInput(
    val studentId: String = "",
    val password: String = "",
)

/** 设置分区 UI 状态；登录态以已保存凭据为准（非草稿输入）。 */
data class ShowerSettingsUiState(
    val isLoggedIn: Boolean = false,
    val savedApikey: String = "",
    val apikeyInput: String = "",
    val holdApiKeyInput: String = "",
    val pairInputs: List<ShowerPairInput> = emptyList(),
    val isSaving: Boolean = false,
) {
    val canSave: Boolean
        get() = !isSaving
}

/** 设置分区用户操作。 */
sealed interface ShowerSettingsAction {
    data class ApikeyChange(
        val value: String,
    ) : ShowerSettingsAction

    data class HoldApiKeyChange(
        val value: String,
    ) : ShowerSettingsAction

    data class StudentIdChange(
        val index: Int,
        val value: String,
    ) : ShowerSettingsAction

    data class PasswordChange(
        val index: Int,
        val value: String,
    ) : ShowerSettingsAction

    data object AddPair : ShowerSettingsAction

    data class RemovePair(
        val index: Int,
    ) : ShowerSettingsAction

    /** 长按拖拽落位：把 from 行移动到 to 行（列表顺序即分配优先级）。 */
    data class ReorderPair(
        val from: Int,
        val to: Int,
    ) : ShowerSettingsAction

    data object SaveCredentials : ShowerSettingsAction

    data object SaveHoldApiKey : ShowerSettingsAction

    data object Login : ShowerSettingsAction

    data object Logout : ShowerSettingsAction
}

/**
 * 浴室设置分区 ViewModel：API Key 登录/退出与账密组保存三条路径互不携带对方数据；
 * 进入页面零网络请求，登录态读已保存凭据。
 */
@HiltViewModel
class ShowerSettingsViewModel
    @Inject
    constructor(
        private val repository: ShowerRepository,
    ) : ViewModel() {
        private val draft =
            MutableStateFlow(
                ShowerDraft.from(repository.credentials.value),
            )
        private val _messages = MutableSharedFlow<String>(extraBufferCapacity = MESSAGE_BUFFER)

        /** 一次性用户消息（Toast 通道，不回放）。 */
        val messages: SharedFlow<String> = _messages.asSharedFlow()

        /** 一次性用户消息（Toast 通道，不回放）；复制成功等瞬时提示复用本通道。 */
        fun showMessage(message: String) {
            _messages.tryEmit(message)
        }

        /** 设置分区 UI 状态。 */
        val uiState: StateFlow<ShowerSettingsUiState> =
            combine(repository.credentials, draft) { credentials, form ->
                ShowerSettingsUiState(
                    isLoggedIn = credentials.apikey.isNotBlank(),
                    savedApikey = credentials.apikey,
                    apikeyInput = form.apikeyInput,
                    holdApiKeyInput = form.holdApiKeyInput,
                    pairInputs = form.pairInputs,
                    isSaving = form.isSaving,
                )
            }.stateIn(
                scope = viewModelScope,
                started = SharingStarted.Eagerly,
                initialValue = ShowerSettingsUiState(),
            )

        fun onAction(action: ShowerSettingsAction) {
            when (action) {
                is ShowerSettingsAction.ApikeyChange -> {
                    draft.update { current -> current.copy(apikeyInput = action.value) }
                }

                is ShowerSettingsAction.HoldApiKeyChange -> {
                    draft.update { current -> current.copy(holdApiKeyInput = action.value) }
                }

                is ShowerSettingsAction.StudentIdChange -> {
                    draft.update { current ->
                        current.copyAt(action.index) { pair ->
                            pair.copy(studentId = action.value)
                        }
                    }
                }

                is ShowerSettingsAction.PasswordChange -> {
                    draft.update { current ->
                        current.copyAt(action.index) { pair ->
                            pair.copy(
                                password =
                                    ShowerCredentials.normalizePasswordInput(action.value),
                            )
                        }
                    }
                }

                ShowerSettingsAction.AddPair -> {
                    draft.update { current ->
                        current.copy(pairInputs = current.pairInputs + ShowerPairInput())
                    }
                }

                is ShowerSettingsAction.RemovePair -> {
                    draft.update { current ->
                        current.copy(pairInputs = current.pairInputs.removeAt(action.index))
                    }
                }

                is ShowerSettingsAction.ReorderPair -> {
                    draft.update { current -> current.withMoved(action.from, action.to) }
                }

                ShowerSettingsAction.SaveCredentials -> {
                    savePairs()
                }

                ShowerSettingsAction.SaveHoldApiKey -> {
                    saveHoldApiKey()
                }

                ShowerSettingsAction.Login -> {
                    login()
                }

                ShowerSettingsAction.Logout -> {
                    logout()
                }
            }
        }

        /** 登录：持久化输入框中的 API Key（账密组不动）；空白输入提示。 */
        private fun login() {
            val apikey = draft.value.apikeyInput.trim()
            if (apikey.isEmpty()) {
                showMessage(APIKEY_REQUIRED_MESSAGE)
                return
            }
            viewModelScope.launch {
                try {
                    repository.saveCredentials(
                        ShowerCredentials(
                            apikey = apikey,
                            pairs = repository.credentials.value.pairs,
                        ),
                    )
                } catch (error: CancellationException) {
                    throw error
                } catch (error: IOException) {
                    Timber.w(error, "浴室 API Key 保存失败")
                    showMessage(SAVE_FAILED_MESSAGE)
                }
            }
        }

        /** 退出登录：仅清除已保存 API Key；输入框草稿与账密组保留。 */
        private fun logout() {
            viewModelScope.launch {
                try {
                    repository.saveCredentials(
                        ShowerCredentials(
                            apikey = "",
                            pairs = repository.credentials.value.pairs,
                        ),
                    )
                    showMessage(LOGOUT_MESSAGE)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: IOException) {
                    Timber.w(error, "浴室退出登录失败")
                    showMessage(LOGOUT_FAILED_MESSAGE)
                }
            }
        }

        /** 保存账密组草稿；API Key 不在此入口变更（登录独占）。学号或密码不齐备的行不生效。 */
        private fun savePairs() {
            val form = draft.value
            if (form.isSaving) {
                return
            }
            viewModelScope.launch {
                draft.update { current -> current.copy(isSaving = true) }
                try {
                    repository.saveCredentials(
                        ShowerCredentials(
                            apikey = repository.credentials.value.apikey,
                            pairs = form.completedPairs(),
                        ),
                    )
                    showMessage(SAVE_MESSAGE)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: IOException) {
                    Timber.w(error, "浴室凭据保存失败")
                    showMessage(SAVE_FAILED_MESSAGE)
                } finally {
                    draft.update { current -> current.copy(isSaving = false) }
                }
            }
        }

        /** 保存延长服务密钥；独立于 API Key 与账密组保存（hold 端点专用凭据）。 */
        private fun saveHoldApiKey() {
            val holdApiKey = draft.value.holdApiKeyInput.trim()
            viewModelScope.launch {
                try {
                    repository.saveCredentials(
                        ShowerCredentials(
                            apikey = repository.credentials.value.apikey,
                            holdApiKey = holdApiKey,
                            pairs = repository.credentials.value.pairs,
                        ),
                    )
                } catch (error: CancellationException) {
                    throw error
                } catch (error: IOException) {
                    Timber.w(error, "延长服务密钥保存失败")
                    showMessage(SAVE_FAILED_MESSAGE)
                    return@launch
                }
                showMessage(SAVE_MESSAGE)
            }
        }

        private companion object {
            const val SAVE_MESSAGE = "已保存"
            const val SAVE_FAILED_MESSAGE = "保存失败，请重试"
            const val LOGOUT_MESSAGE = "已退出登录"
            const val LOGOUT_FAILED_MESSAGE = "退出登录失败，请重试"
            const val APIKEY_REQUIRED_MESSAGE = "请输入 API Key"
            const val MESSAGE_BUFFER = 8
        }
    }

/** 设置表单草稿。 */
private data class ShowerDraft(
    val apikeyInput: String = "",
    val holdApiKeyInput: String = "",
    val pairInputs: List<ShowerPairInput> = emptyList(),
    val isSaving: Boolean = false,
) {
    /** 学号与密码齐备的行才进入持久化；学号去除首尾空白。 */
    fun completedPairs(): List<ShowerCredentialPair> =
        pairInputs
            .filter { pair ->
                pair.studentId.isNotBlank() &&
                    ShowerCredentials.isValidPassword(pair.password)
            }.map { pair ->
                ShowerCredentialPair(studentId = pair.studentId.trim(), password = pair.password)
            }

    fun copyAt(
        index: Int,
        transform: (ShowerPairInput) -> ShowerPairInput,
    ): ShowerDraft =
        copy(
            pairInputs =
                pairInputs.mapIndexed { i, pair ->
                    if (i ==
                        index
                    ) {
                        transform(pair)
                    } else {
                        pair
                    }
                },
        )

    /** 行移动：from 移出到 to（越界或原位返回原值）。 */
    fun withMoved(
        from: Int,
        to: Int,
    ): ShowerDraft {
        if (from !in pairInputs.indices || to !in pairInputs.indices || from == to) {
            return this
        }
        return copy(
            pairInputs =
                pairInputs.toMutableList().apply {
                    add(to, removeAt(from))
                },
        )
    }

    companion object {
        fun from(credentials: ShowerCredentials): ShowerDraft =
            ShowerDraft(
                apikeyInput = credentials.apikey,
                holdApiKeyInput = credentials.holdApiKey,
                pairInputs =
                    credentials.pairs.map { pair ->
                        ShowerPairInput(pair.studentId, pair.password)
                    },
            )
    }
}

private fun List<ShowerPairInput>.removeAt(index: Int): List<ShowerPairInput> =
    filterIndexed { i, _ -> i != index }
