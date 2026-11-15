package com.ryanliu.flash.penguinlife

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ryanliu.flash.penguinlife.data.PenguinLifeBalanceRepository
import com.ryanliu.flash.penguinlife.data.PenguinLifeBalanceSnapshot
import com.ryanliu.flash.penguinlife.data.penguinLifeUserMessage
import com.ryanliu.flash.penguinlife.session.PenguinLifeLocalSessionStore
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import timber.log.Timber

/** 账户余额卡片界面状态。 */
data class PenguinLifeBalanceCardUiState(
    val isLoggedIn: Boolean = false,
    val balance: PenguinLifeBalanceSnapshot? = null,
    val isLoading: Boolean = false,
    val hasCompletedRefresh: Boolean = false,
    val refreshFailed: Boolean = false,
)

/**
 * 账户余额卡片：进入首页刷新一次（登录态）；网络仅由该刷新触发。
 */
@HiltViewModel
class PenguinLifeBalanceCardViewModel
    @Inject
    constructor(
        private val balanceRepository: PenguinLifeBalanceRepository,
        private val localSessionStore: PenguinLifeLocalSessionStore,
    ) : ViewModel() {
        private val _uiState = MutableStateFlow(PenguinLifeBalanceCardUiState())
        private var refreshJob: Job? = null
        val uiState: StateFlow<PenguinLifeBalanceCardUiState> = _uiState.asStateFlow()

        private val _messages = MutableSharedFlow<String>(extraBufferCapacity = MESSAGE_BUFFER)

        /** 一次性用户消息（Toast 通道，不回放）。 */
        val messages: SharedFlow<String> = _messages.asSharedFlow()

        private fun showMessage(message: String) {
            _messages.tryEmit(message)
        }

        init {
            viewModelScope.launch {
                localSessionStore.session.collect { session ->
                    val wasLoggedIn = _uiState.value.isLoggedIn
                    _uiState.value = _uiState.value.copy(isLoggedIn = session.isLoggedIn)
                    // 未登录 → 登录跃迁时刷新一次；退出登录时清展示。
                    if (!wasLoggedIn && session.isLoggedIn) {
                        refresh()
                    }
                    if (!session.isLoggedIn) {
                        _uiState.value =
                            PenguinLifeBalanceCardUiState(isLoading = _uiState.value.isLoading)
                    }
                }
            }
        }

        /**
         * 进入首页触发一次刷新（登录态）。
         */
        fun refreshOnEntry() {
            if (_uiState.value.isLoggedIn) {
                refresh()
            }
        }

        private fun refresh() {
            if (refreshJob?.isActive == true) {
                return
            }
            refreshJob =
                viewModelScope.launch {
                    _uiState.value = _uiState.value.copy(isLoading = true, refreshFailed = false)
                    balanceRepository
                        .fetchBalance()
                        .fold(
                            onSuccess = { balance ->
                                _uiState.value = _uiState.value.copy(balance = balance)
                            },
                            onFailure = { error ->
                                Timber.w(error, "余额刷新失败")
                                showMessage(error.penguinLifeUserMessage())
                                _uiState.value =
                                    _uiState.value.copy(
                                        refreshFailed = true,
                                    )
                            },
                        )
                    _uiState.value =
                        _uiState.value.copy(isLoading = false, hasCompletedRefresh = true)
                }
        }

        private companion object {
            const val MESSAGE_BUFFER = 8
        }
    }
