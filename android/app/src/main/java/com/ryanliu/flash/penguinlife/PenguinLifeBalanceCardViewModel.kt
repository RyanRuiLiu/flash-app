package com.ryanliu.flash.penguinlife

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ryanliu.flash.core.logging.OperationTrace
import com.ryanliu.flash.core.network.NetworkWatcher
import com.ryanliu.flash.core.network.RefreshAttemptResult
import com.ryanliu.flash.core.network.RefreshExecutor
import com.ryanliu.flash.penguinlife.data.PenguinLifeBalanceRepository
import com.ryanliu.flash.penguinlife.data.PenguinLifeBalanceSnapshot
import com.ryanliu.flash.penguinlife.session.PenguinLifeLocalSessionStore
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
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
 * 账户余额卡片：展示余额与刷新状态，刷新由首页统一编排；
 * 网络未就绪时静默等待后自动发起。
 */
@HiltViewModel
class PenguinLifeBalanceCardViewModel
    @Inject
    constructor(
        private val balanceRepository: PenguinLifeBalanceRepository,
        private val localSessionStore: PenguinLifeLocalSessionStore,
        networkWatcher: NetworkWatcher,
    ) : ViewModel() {
        private val _uiState = MutableStateFlow(PenguinLifeBalanceCardUiState())
        private val refreshExecutor = RefreshExecutor(networkWatcher, log)
        private var sessionGeneration = 0L
        val uiState: StateFlow<PenguinLifeBalanceCardUiState> = _uiState.asStateFlow()

        init {
            viewModelScope.launch {
                localSessionStore.session.collect { session ->
                    sessionGeneration += 1
                    _uiState.value = _uiState.value.copy(isLoggedIn = session.isLoggedIn)
                    // 退出登录时清展示；登录后的刷新由首页统一触发。
                    if (!session.isLoggedIn) {
                        _uiState.value =
                            PenguinLifeBalanceCardUiState(isLoading = _uiState.value.isLoading)
                    }
                }
            }
        }

        /** 首页触发刷新（登录态）；reason 进入刷新执行器日志。 */
        fun refreshOnEntry(reason: String = "entry") {
            if (_uiState.value.isLoggedIn) {
                viewModelScope.launch { refreshAwait(reason = reason) }
            }
        }

        /** 下拉刷新等待本次执行结束（登录态）。 */
        suspend fun refreshAwait(reason: String = "entry") {
            if (!_uiState.value.isLoggedIn) {
                return
            }
            val scope = sessionGeneration
            refreshExecutor.run(reason = reason, scope = scope) {
                RefreshAttemptResult(result = refreshOnce())
            }
        }

        private fun isCurrentSession(
            generation: Long,
            token: String,
        ): Boolean {
            val current = localSessionStore.session.value
            return generation == sessionGeneration && current.isLoggedIn && current.token == token
        }

        private suspend fun refreshOnce(): Result<Unit> =
            OperationTrace.run(log, "balance-refresh") {
                val generation = sessionGeneration
                val token = localSessionStore.session.value.token
                if (!isCurrentSession(generation, token)) {
                    throw CancellationException("session changed")
                }
                _uiState.value = _uiState.value.copy(isLoading = true, refreshFailed = false)
                try {
                    val result = balanceRepository.fetchBalance()
                    if (!isCurrentSession(generation, token)) {
                        throw CancellationException("session changed")
                    }
                    result.fold(
                        onSuccess = { balance ->
                            _uiState.value = _uiState.value.copy(balance = balance)
                            success("balance refreshed")
                        },
                        onFailure = { error ->
                            // 失败清旧余额：卡片以「—」呈现，不保留过期数据。
                            _uiState.value =
                                _uiState.value.copy(
                                    balance = null,
                                    refreshFailed = true,
                                )
                            failure(error, "balance refresh failed")
                        },
                    )
                    result.map { }
                } finally {
                    if (isCurrentSession(generation, token)) {
                        _uiState.value =
                            _uiState.value.copy(isLoading = false, hasCompletedRefresh = true)
                    }
                }
            }
    }
