package com.ryanliu.flash.shower.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ryanliu.flash.shower.data.ShowerCredentials
import com.ryanliu.flash.shower.data.ShowerRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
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

/** 浴室设置分区 ViewModel。 */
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

        private fun showMessage(message: String) {
            _messages.tryEmit(message)
        }

        /** 设置分区 UI 状态。 */
        val uiState: StateFlow<ShowerSettingsUiState> =
            combine(
                repository.preferences,
                draft,
            ) { prefs, form ->
                ShowerSettingsUiState(
                    preferencesReady = true,
                    enabled = prefs.enabled,
                    tokenInput = form.tokenInput,
                    studentIdInput = form.studentIdInput,
                    passwordInput = form.passwordInput,
                    isSaving = form.isSaving,
                    isClearConfirmVisible = form.isClearConfirmVisible,
                )
            }.stateIn(
                scope = viewModelScope,
                started = SharingStarted.Eagerly,
                initialValue =
                    ShowerSettingsUiState(
                        preferencesReady = true,
                        enabled = repository.preferences.value.enabled,
                    ),
            )

        fun onAction(action: ShowerSettingsAction) {
            when (action) {
                is ShowerSettingsAction.EnabledChange -> {
                    viewModelScope.launch {
                        repository.setEnabled(enabled = action.enabled)
                    }
                }

                is ShowerSettingsAction.TokenInputChange -> {
                    draft.update { current -> current.copy(tokenInput = action.value) }
                }

                is ShowerSettingsAction.StudentIdInputChange -> {
                    draft.update { current -> current.copy(studentIdInput = action.value) }
                }

                is ShowerSettingsAction.PasswordInputChange -> {
                    draft.update { current ->
                        current.copy(
                            passwordInput = ShowerCredentials.normalizePasswordInput(action.value),
                        )
                    }
                }

                ShowerSettingsAction.SaveCredentials -> {
                    saveCredentials()
                }

                ShowerSettingsAction.RequestClearCredentials -> {
                    draft.update { current -> current.copy(isClearConfirmVisible = true) }
                }

                ShowerSettingsAction.DismissClearCredentials -> {
                    draft.update { current -> current.copy(isClearConfirmVisible = false) }
                }

                ShowerSettingsAction.ConfirmClearCredentials -> {
                    clearCredentials()
                }
            }
        }

        private fun saveCredentials() {
            val form = draft.value
            if (!form.canSave) {
                return
            }
            viewModelScope.launch {
                draft.update { current -> current.copy(isSaving = true) }
                repository.saveCredentials(
                    ShowerCredentials(
                        token = form.tokenInput.trim(),
                        studentId = form.studentIdInput.trim(),
                        password = form.passwordInput,
                    ),
                )
                draft.update { current ->
                    current.copy(isSaving = false)
                }
                showMessage(SAVE_MESSAGE)
            }
        }

        private fun clearCredentials() {
            viewModelScope.launch {
                draft.update { current -> current.copy(isClearConfirmVisible = false) }
                repository.clearCredentials()
                draft.value = ShowerDraft.from(ShowerCredentials())
            }
        }

        private companion object {
            const val SAVE_MESSAGE = "已保存"
            const val MESSAGE_BUFFER = 8
        }
    }

/** 设置分区用户操作。 */
sealed interface ShowerSettingsAction {
    data class EnabledChange(
        val enabled: Boolean,
    ) : ShowerSettingsAction

    data class TokenInputChange(
        val value: String,
    ) : ShowerSettingsAction

    data class StudentIdInputChange(
        val value: String,
    ) : ShowerSettingsAction

    data class PasswordInputChange(
        val value: String,
    ) : ShowerSettingsAction

    data object SaveCredentials : ShowerSettingsAction

    data object RequestClearCredentials : ShowerSettingsAction

    data object ConfirmClearCredentials : ShowerSettingsAction

    data object DismissClearCredentials : ShowerSettingsAction
}

/** 设置分区 UI 状态。 */
data class ShowerSettingsUiState(
    val preferencesReady: Boolean = false,
    val enabled: Boolean = true,
    val tokenInput: String = "",
    val studentIdInput: String = "",
    val passwordInput: String = "",
    val isSaving: Boolean = false,
    val isClearConfirmVisible: Boolean = false,
) {
    val canSave: Boolean
        get() =
            !isSaving &&
                tokenInput.trim().isNotEmpty() &&
                studentIdInput.trim().isNotEmpty() &&
                ShowerCredentials.isValidPassword(passwordInput)
}

/** 设置表单草稿。 */
private data class ShowerDraft(
    val tokenInput: String = "",
    val studentIdInput: String = "",
    val passwordInput: String = "",
    val isSaving: Boolean = false,
    val isClearConfirmVisible: Boolean = false,
) {
    val canSave: Boolean
        get() =
            tokenInput.trim().isNotEmpty() &&
                studentIdInput.trim().isNotEmpty() &&
                ShowerCredentials.isValidPassword(passwordInput)

    companion object {
        fun from(credentials: ShowerCredentials): ShowerDraft =
            ShowerDraft(
                tokenInput = credentials.token,
                studentIdInput = credentials.studentId,
                passwordInput = credentials.password,
            )
    }
}
