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
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import timber.log.Timber

/** 单行账号输入：学号 + 密码。 */
data class ShowerPairInput(
    val studentId: String = "",
    val password: String = "",
)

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
            draft
                .map { form ->
                    ShowerSettingsUiState(
                        apikeyInput = form.apikeyInput,
                        pairInputs = form.pairInputs,
                        isSaving = form.isSaving,
                        isClearConfirmVisible = form.isClearConfirmVisible,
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

        /** 保存：学号或密码不齐备的行不生效；学号去除首尾空白。 */
        private fun saveCredentials() {
            val form = draft.value
            if (!form.canSave) {
                return
            }
            viewModelScope.launch {
                draft.update { current -> current.copy(isSaving = true) }
                try {
                    repository.saveCredentials(
                        ShowerCredentials(
                            apikey = form.apikeyInput.trim(),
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

        private fun clearCredentials() {
            viewModelScope.launch {
                draft.update { current -> current.copy(isClearConfirmVisible = false) }
                try {
                    repository.clearCredentials()
                    draft.value = ShowerDraft.from(ShowerCredentials())
                } catch (error: CancellationException) {
                    throw error
                } catch (error: IOException) {
                    Timber.w(error, "浴室凭据清除失败")
                    showMessage(CLEAR_FAILED_MESSAGE)
                }
            }
        }

        private companion object {
            const val SAVE_MESSAGE = "已保存"
            const val SAVE_FAILED_MESSAGE = "保存失败，请重试"
            const val CLEAR_FAILED_MESSAGE = "清除失败，请重试"
            const val MESSAGE_BUFFER = 8
        }
    }

/** 设置分区用户操作。 */
sealed interface ShowerSettingsAction {
    data class ApikeyChange(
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

    data object SaveCredentials : ShowerSettingsAction

    data object RequestClearCredentials : ShowerSettingsAction

    data object ConfirmClearCredentials : ShowerSettingsAction

    data object DismissClearCredentials : ShowerSettingsAction
}

/** 设置分区 UI 状态。 */
data class ShowerSettingsUiState(
    val apikeyInput: String = "",
    val pairInputs: List<ShowerPairInput> = emptyList(),
    val isSaving: Boolean = false,
    val isClearConfirmVisible: Boolean = false,
)

/** 设置表单草稿。 */
private data class ShowerDraft(
    val apikeyInput: String = "",
    val pairInputs: List<ShowerPairInput> = emptyList(),
    val isSaving: Boolean = false,
    val isClearConfirmVisible: Boolean = false,
) {
    val canSave: Boolean
        get() = !isSaving && apikeyInput.isNotBlank()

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

    companion object {
        fun from(credentials: ShowerCredentials): ShowerDraft =
            ShowerDraft(
                apikeyInput = credentials.apikey,
                pairInputs =
                    credentials.pairs.map { pair ->
                        ShowerPairInput(pair.studentId, pair.password)
                    },
            )
    }
}

private fun List<ShowerPairInput>.removeAt(index: Int): List<ShowerPairInput> =
    filterIndexed { i, _ -> i != index }
