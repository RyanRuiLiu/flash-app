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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ryanliu.flash.R
import com.ryanliu.flash.core.logging.OperationTrace
import com.ryanliu.flash.penguinlife.PenguinLifeBalanceCard
import com.ryanliu.flash.penguinlife.PenguinLifeBalanceCardViewModel
import com.ryanliu.flash.penguinlife.PenguinLifeDeviceControlCard
import com.ryanliu.flash.penguinlife.PenguinLifeWaterCard
import com.ryanliu.flash.penguinlife.PenguinLifeWaterCardViewModel
import com.ryanliu.flash.penguinlife.washer.PenguinLifeWasherCard
import com.ryanliu.flash.penguinlife.washer.PenguinLifeWasherCardViewModel
import com.ryanliu.flash.shower.home.ShowerStatusCard
import com.ryanliu.flash.shower.home.ShowerStatusCardViewModel
import com.ryanliu.flash.ui.theme.Tokens
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("HomeScreen")

/**
 * 首页：功能卡片列表，卡片可由多个数据源共同提供。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onNavigateToSettings: () -> Unit,
    onNavigateToScan: () -> Unit,
    onOpenWasher: (goodsId: String, deviceName: String) -> Unit,
) {
    val balanceViewModel: PenguinLifeBalanceCardViewModel = hiltViewModel()
    val waterViewModel: PenguinLifeWaterCardViewModel = hiltViewModel()
    val washerCardViewModel: PenguinLifeWasherCardViewModel = hiltViewModel()
    val showerViewModel: ShowerStatusCardViewModel = hiltViewModel()
    val networkViewModel: HomeNetworkViewModel = hiltViewModel()
    val washerCardState by washerCardViewModel.cardState.collectAsStateWithLifecycle()
    val refreshScope = rememberCoroutineScope()
    var isPullRefreshing by remember { mutableStateOf(false) }

    Scaffold(
        topBar = { HomeTopBar(onNavigateToSettings) },
    ) { innerPadding ->
        val refreshAllAwait: suspend (String) -> Unit = { trigger ->
            logHomeRefresh(trigger)
            coroutineScope {
                launch { balanceViewModel.refreshAwait(reason = trigger) }
                launch { waterViewModel.refreshAwait(reason = trigger) }
                launch { washerCardViewModel.refreshAwait(reason = trigger) }
                launch { showerViewModel.refreshAwait() }
            }
        }
        HomeRefreshEffects(
            balanceViewModel = balanceViewModel,
            waterViewModel = waterViewModel,
            washerCardViewModel = washerCardViewModel,
            showerViewModel = showerViewModel,
            networkViewModel = networkViewModel,
            isLoggedIn = washerCardState.isLoggedIn,
            isSessionHydrated = washerCardState.isSessionHydrated,
        )
        HomePullToRefreshContent(
            onNavigateToScan = onNavigateToScan,
            onOpenWasher = onOpenWasher,
            isRefreshing = isPullRefreshing,
            onRefresh = {
                if (!isPullRefreshing) {
                    isPullRefreshing = true
                    refreshScope.launch {
                        try {
                            refreshAllAwait("pull-to-refresh")
                        } finally {
                            isPullRefreshing = false
                        }
                    }
                }
            },
            modifier = Modifier.padding(innerPadding),
        )
    }
}

private fun logHomeRefresh(trigger: String) {
    OperationTrace.event(
        logger = log,
        action = "home-refresh",
        category = "process",
        outcome = null,
        message = "home refresh requested by {}",
        trigger,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeTopBar(onNavigateToSettings: () -> Unit) {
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
}

/** 首页自动刷新触发：回前台、网络恢复、页面可见与登录跃迁统一经同一编排。 */
@Composable
private fun HomeRefreshEffects(
    balanceViewModel: PenguinLifeBalanceCardViewModel,
    waterViewModel: PenguinLifeWaterCardViewModel,
    washerCardViewModel: PenguinLifeWasherCardViewModel,
    showerViewModel: ShowerStatusCardViewModel,
    networkViewModel: HomeNetworkViewModel,
    isLoggedIn: Boolean,
    isSessionHydrated: Boolean,
) {
    val refreshAll: (String) -> Unit = { trigger ->
        logHomeRefresh(trigger)
        balanceViewModel.refreshOnEntry(reason = trigger)
        waterViewModel.refreshOnEntry(reason = trigger)
        washerCardViewModel.refreshOnEntry(reason = trigger)
        showerViewModel.refresh()
    }
    HomeForegroundRefreshEffect { refreshAll("foreground") }
    HomeNetworkRefreshEffect(networkViewModel.restored) { refreshAll("network-restored") }
    // 等待会话水合后再发起首次统一刷新；冷启动已登录由 home-visible 覆盖，不重复触发 login。
    var initialRefreshDone by remember { mutableStateOf(false) }
    var previousLoggedIn by remember { mutableStateOf(false) }
    LaunchedEffect(isSessionHydrated, isLoggedIn) {
        if (!isSessionHydrated) {
            return@LaunchedEffect
        }
        if (!initialRefreshDone) {
            initialRefreshDone = true
            previousLoggedIn = isLoggedIn
            refreshAll("home-visible")
            return@LaunchedEffect
        }
        if (isLoggedIn && !previousLoggedIn) {
            previousLoggedIn = isLoggedIn
            refreshAll("login")
        } else {
            previousLoggedIn = isLoggedIn
        }
    }
}

/** 下拉刷新等待全部卡片完成后收起指示器；其余入口仍为单次触发式刷新。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomePullToRefreshContent(
    onNavigateToScan: () -> Unit,
    onOpenWasher: (goodsId: String, deviceName: String) -> Unit,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state = rememberPullToRefreshState()
    val showPullIndicator = isRefreshing || (!state.isAnimating && state.distanceFraction > 0f)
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
            item {
                PenguinLifeWasherCard(
                    onOpenDevice = onOpenWasher,
                )
            }
            item { PenguinLifeDeviceControlCard(onNavigateToScan = onNavigateToScan) }
            item { ShowerStatusCard() }
        }
        if (showPullIndicator) {
            PullToRefreshDefaults.Indicator(
                modifier = Modifier.align(Alignment.TopCenter),
                isRefreshing = isRefreshing,
                state = state,
                maxDistance = Tokens.PullToRefreshThreshold,
            )
        }
    }
}

/** 后台回到前台（ON_STOP → ON_START）触发；页面重新进入由 HomeScreen 组合期刷新触发。 */
@Composable
private fun HomeForegroundRefreshEffect(onRefresh: () -> Unit) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val wasStopped = remember { mutableStateOf(false) }
    val latestOnRefresh by rememberUpdatedState(onRefresh)

    DisposableEffect(lifecycle) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_STOP) {
                    wasStopped.value = true
                }
                if (event == Lifecycle.Event.ON_START && wasStopped.value) {
                    wasStopped.value = false
                    latestOnRefresh()
                }
            }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
}

/** 网络丢失→恢复跃迁时刷新全部卡片；与下拉/回前台共用同一扇出。 */
@Composable
private fun HomeNetworkRefreshEffect(
    restored: Flow<Unit>,
    onRefresh: () -> Unit,
) {
    val latestOnRefresh by rememberUpdatedState(onRefresh)
    LaunchedEffect(restored) {
        restored.collect {
            latestOnRefresh()
        }
    }
}
