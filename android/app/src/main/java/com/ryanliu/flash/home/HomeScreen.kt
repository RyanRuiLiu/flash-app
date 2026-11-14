package com.ryanliu.flash.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.pullToRefresh
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.ryanliu.flash.R
import com.ryanliu.flash.penguinlife.PenguinLifeBalanceCard
import com.ryanliu.flash.penguinlife.PenguinLifeBalanceCardViewModel
import com.ryanliu.flash.penguinlife.PenguinLifeWaterCard
import com.ryanliu.flash.penguinlife.PenguinLifeWaterCardViewModel
import com.ryanliu.flash.ui.theme.Tokens

/**
 * 首页：功能卡片列表，卡片可由多个数据源共同提供；
 * 下拉刷新与从后台回到前台时刷新各卡片。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(onNavigateToSettings: () -> Unit) {
    val balanceViewModel: PenguinLifeBalanceCardViewModel = hiltViewModel()
    val waterViewModel: PenguinLifeWaterCardViewModel = hiltViewModel()
    val balanceState by balanceViewModel.uiState.collectAsState()
    val waterState by waterViewModel.uiState.collectAsState()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(text = stringResource(R.string.app_name)) },
                actions = {
                    IconButton(onClick = onNavigateToSettings) {
                        Icon(
                            imageVector = Icons.Filled.MoreVert,
                            contentDescription = stringResource(R.string.settings),
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        HomeForegroundRefreshEffect {
            balanceViewModel.refreshOnEntry()
            waterViewModel.refreshOnEntry()
        }
        HomePullToRefreshContent(
            isRefreshing = balanceState.isLoading || waterState.isLoading,
            onRefresh = {
                balanceViewModel.refreshOnEntry()
                waterViewModel.refreshOnEntry()
            },
            modifier = Modifier.padding(innerPadding),
        )
    }
}

/** 首页下拉刷新容器：官方 pullToRefresh 修饰符（阈值旧版 48dp）+ 官方指示器。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomePullToRefreshContent(
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state = rememberPullToRefreshState()
    Box(
        modifier =
            modifier.pullToRefresh(
                isRefreshing = isRefreshing,
                state = state,
                onRefresh = onRefresh,
                threshold = Tokens.PullToRefreshThreshold,
            ),
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(Tokens.SpacingMedium),
            contentPadding = PaddingValues(Tokens.SpacingLarge),
        ) {
            item { PenguinLifeBalanceCard() }
            item { PenguinLifeWaterCard() }
        }
        PullToRefreshDefaults.Indicator(
            modifier = Modifier.align(Alignment.TopCenter),
            isRefreshing = isRefreshing,
            state = state,
        )
    }
}

/**
 * 从后台回到前台时触发刷新：仅 ON_STOP → ON_START 跃迁（冷启动首刷由
 * 卡片 ViewModel 的登录态跃迁负责，设置页返回不经过生命周期事件不刷新）。
 */
@Composable
private fun HomeForegroundRefreshEffect(onRefresh: () -> Unit) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val wasStopped = remember { mutableStateOf(false) }
    val latestOnRefresh by rememberUpdatedState(onRefresh)

    DisposableEffect(lifecycle) {
        val observer =
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_STOP -> {
                        wasStopped.value = true
                    }

                    Lifecycle.Event.ON_START -> {
                        if (wasStopped.value) {
                            wasStopped.value = false
                            latestOnRefresh()
                        }
                    }

                    else -> {
                        Unit
                    }
                }
            }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
}
