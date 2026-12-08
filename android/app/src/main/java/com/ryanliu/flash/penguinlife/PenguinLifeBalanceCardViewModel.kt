package com.ryanliu.flash.penguinlife

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ryanliu.flash.core.logging.OperationTrace
import com.ryanliu.flash.core.network.NetworkWatcher
import com.ryanliu.flash.penguinlife.data.PenguinLifeBalanceRepository
import com.ryanliu.flash.penguinlife.data.PenguinLifeBalanceSnapshot
import com.ryanliu.flash.penguinlife.session.PenguinLifeLocalSessionStore
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("PenguinLifeBalanceCardViewModel")

/** 账户余额卡片界面状态。 */
data class PenguinLifeBalanceCardUiState(
    val isLoggedIn: Boolean = false,
    val balance: PenguinLifeBalanceSnapshot? = null,
    val isLoading: Boolean = false,
    val hasCompletedRefresh: Boolean = false,
    val refreshFailed: Boolean = false,
)

/**
 * 账户余额卡片：进入首页刷新一次（登录态）；网络未就绪时静默等待后自动发起。
 */
@HiltViewModel
class PenguinLifeBalanceCardViewModel
    @Inject
    constructor(
        private val balanceRepository: PenguinLifeBalanceRepository,
        private val localSessionStore: PenguinLifeLocalSessionStore,
        private val networkWatcher: NetworkWatcher,
    ) : ViewModel() {
        private val _uiState = MutableStateFlow(PenguinLifeBalanceCardUiState())
        private var refreshJob: Job? = null
        val uiState: StateFlow<PenguinLifeBalanceCardUiState> = _uiState.asStateFlow()

        init {
            viewModelScope.launch {
                // 网络验证恢复跃迁：门等待超时后的兜底重试点（失败态由此自动补载）。
                networkWatcher.isNetworkValidated.collect { validated ->
                    if (validated) {
                        refreshOnEntry()
                    }
                }
            }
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
                    OperationTrace.run(log, "balance-refresh") {
                        _uiState.value =
                            _uiState.value.copy(isLoading = true, refreshFailed = false)
                        balanceRepository
                            .fetchBalance()
                            .fold(
                                onSuccess = { balance ->
                                    _uiState.value = _uiState.value.copy(balance = balance)
                                    success("balance refreshed")
                                },
                                onFailure = { error ->
                                    // 失败清旧余额：卡片以「—」呈现，不保留过期数据。
                                    _uiState.value =
                                        _uiState.value.copy(balance = null, refreshFailed = true)
                                    failure(error, "balance refresh failed")
                                },
                            )
                        _uiState.value =
                            _uiState.value.copy(isLoading = false, hasCompletedRefresh = true)
                    }
                }
        }
    }
