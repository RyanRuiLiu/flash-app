package com.ryanliu.flash.shower.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ryanliu.flash.core.logging.OperationTrace
import com.ryanliu.flash.shower.data.ShowerAuthRepository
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
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("ShowerSettingsViewModel")

/** 单行账号输入：学号 + 密码。 */
data class ShowerPairInput(
    val studentId: String = "",
    val password: String = "",
)

/** 设置分区 UI 状态；登录态以已保存账号会话为准，账密组以草稿为准。 */
data class ShowerSettingsUiState(
    val isLoggedIn: Boolean = false,
    val accountLabel: String = "",
    val accountId: String = "",
    val pairInputs: List<ShowerPairInput> = emptyList(),
    val isSaving: Boolean = false,
) {
    val canSave: Boolean
        get() = !isSaving
}

/** 设置分区用户操作。 */
sealed interface ShowerSettingsAction {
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

    data object Login : ShowerSettingsAction

    data object Logout : ShowerSettingsAction
}

/**
 * 浴室设置分区 ViewModel：账号登录/退出与账密组保存互不携带对方数据；
 * 进入页面零网络请求，登录态读已保存会话。
 */
@HiltViewModel
class ShowerSettingsViewModel
    @Inject
    constructor(
        private val repository: ShowerRepository,
        private val authRepository: ShowerAuthRepository,
    ) : ViewModel() {
        private val draft =
            MutableStateFlow(
                ShowerDraft.from(repository.credentials.value),
            )
        private val mutableMessages =
            MutableSharedFlow<String>(extraBufferCapacity = MESSAGE_BUFFER)
        private val mutableBrowserUrls = MutableSharedFlow<String>(extraBufferCapacity = 1)

        /** 一次性用户消息（Toast 通道，不回放）。 */
        val messages: SharedFlow<String> = mutableMessages.asSharedFlow()

        /** 需要交给系统浏览器打开的账号中心授权地址。 */
        val browserUrls: SharedFlow<String> = mutableBrowserUrls.asSharedFlow()

        init {
            viewModelScope.launch {
                authRepository.messages.collect { message -> showMessage(message) }
            }
        }

        /** 一次性用户消息（Toast 通道，不回放）。 */
        fun showMessage(message: String) {
            mutableMessages.tryEmit(message)
        }

        /** 设置分区 UI 状态。 */
        val uiState: StateFlow<ShowerSettingsUiState> =
            combine(repository.credentials, authRepository.session, draft) {
                credentials,
                session,
                form,
                ->
                ShowerSettingsUiState(
                    isLoggedIn = session.isLoggedIn,
                    accountLabel = session.accountLabel,
                    accountId = session.subject,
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

                ShowerSettingsAction.Login -> {
                    login()
                }

                ShowerSettingsAction.Logout -> {
                    logout()
                }
            }
        }

        /** 生成授权地址并交给界面打开系统浏览器。 */
        private fun login() {
            viewModelScope.launch {
                OperationTrace.run(log, "shower-settings-login") {
                    authRepository.beginAuthorization().fold(
                        onSuccess = { url ->
                            mutableBrowserUrls.emit(url)
                            success("shower authorization url emitted")
                        },
                        onFailure = { error ->
                            showMessage(LOGIN_FAILED_MESSAGE)
                            failure(error, "shower authorization url build failed")
                        },
                    )
                }
            }
        }

        /** 退出登录：清除已保存账号会话；账密组保留。 */
        private fun logout() {
            viewModelScope.launch {
                OperationTrace.run(log, "shower-settings-logout") {
                    try {
                        authRepository.logout()
                        showMessage(LOGOUT_MESSAGE)
                        success("shower session cleared")
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: IOException) {
                        showMessage(LOGOUT_FAILED_MESSAGE)
                        failure(error, "shower session clear failed")
                    }
                }
            }
        }

        /** 保存账密组草稿；账号会话不在此入口变更（登录独占）。学号或密码不齐备的行不生效。 */
        private fun savePairs() {
            val form = draft.value
            if (form.isSaving) {
                return
            }
            viewModelScope.launch {
                OperationTrace.run(log, "shower-settings-save") {
                    draft.update { current -> current.copy(isSaving = true) }
                    try {
                        repository.saveCredentials(
                            ShowerCredentials(pairs = form.completedPairs()),
                        )
                        showMessage(SAVE_MESSAGE)
                        success("shower credential pairs saved")
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: IOException) {
                        showMessage(SAVE_FAILED_MESSAGE)
                        failure(error, "shower credential pairs save failed")
                    } finally {
                        draft.update { current -> current.copy(isSaving = false) }
                    }
                }
            }
        }

        private companion object {
            const val SAVE_MESSAGE = "已保存"
            const val SAVE_FAILED_MESSAGE = "保存失败，请重试"
            const val LOGIN_FAILED_MESSAGE = "登录失败，请重试"
            const val LOGOUT_MESSAGE = "已退出登录"
            const val LOGOUT_FAILED_MESSAGE = "退出登录失败，请重试"
            const val MESSAGE_BUFFER = 8
        }
    }

/** 设置表单草稿。 */
private data class ShowerDraft(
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
                pairInputs =
                    credentials.pairs.map { pair ->
                        ShowerPairInput(pair.studentId, pair.password)
                    },
            )
    }
}

private fun List<ShowerPairInput>.removeAt(index: Int): List<ShowerPairInput> =
    filterIndexed { i, _ -> i != index }
