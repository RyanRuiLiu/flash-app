package com.ryanliu.flash.penguinlife

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ryanliu.flash.penguinlife.data.PenguinLifeTokenCoinRepository
import com.ryanliu.flash.penguinlife.data.PenguinLifeWaterHomeStats
import com.ryanliu.flash.penguinlife.data.PenguinLifeWaterRepository
import com.ryanliu.flash.penguinlife.remote.penguinLifeUserMessage
import com.ryanliu.flash.penguinlife.session.PenguinLifeLocalSessionStore
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** 饮水统计卡片界面状态。 */
data class PenguinLifeWaterCardUiState(
    val isLoggedIn: Boolean = false,
    val stats: PenguinLifeWaterHomeStats? = null,
    val tokenCoinFen: Long? = null,
    val isLoading: Boolean = false,
    val refreshFailed: Boolean = false,
    val errorMessage: String? = null,
)

/**
 * 饮水统计卡片：进入首页刷新一次（登录态）；网络仅由该刷新触发。
 */
@HiltViewModel
class PenguinLifeWaterCardViewModel
    @Inject
    constructor(
        private val waterRepository: PenguinLifeWaterRepository,
        private val tokenCoinRepository: PenguinLifeTokenCoinRepository,
        private val localSessionStore: PenguinLifeLocalSessionStore,
    ) : ViewModel() {
        private val _uiState = MutableStateFlow(PenguinLifeWaterCardUiState())
        val uiState: StateFlow<PenguinLifeWaterCardUiState> = _uiState.asStateFlow()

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
                            PenguinLifeWaterCardUiState(isLoading = _uiState.value.isLoading)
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
            viewModelScope.launch {
                _uiState.value = _uiState.value.copy(isLoading = true, refreshFailed = false)
                val waterDeferred =
                    launch {
                        waterRepository
                            .refreshTodayYesterday()
                            .fold(
                                onSuccess = { stats ->
                                    _uiState.value = _uiState.value.copy(stats = stats)
                                },
                                onFailure = { error ->
                                    _uiState.value =
                                        _uiState.value.copy(
                                            refreshFailed = true,
                                            errorMessage = error.penguinLifeUserMessage(),
                                        )
                                },
                            )
                    }
                val coinDeferred =
                    launch {
                        tokenCoinRepository
                            .fetchTokenCoinFen()
                            .fold(
                                onSuccess = { fen ->
                                    _uiState.value = _uiState.value.copy(tokenCoinFen = fen)
                                },
                                onFailure = { error ->
                                    _uiState.value =
                                        _uiState.value.copy(
                                            refreshFailed = true,
                                            errorMessage = error.penguinLifeUserMessage(),
                                        )
                                },
                            )
                    }
                waterDeferred.join()
                coinDeferred.join()
                _uiState.value = _uiState.value.copy(isLoading = false)
            }
        }
    }
