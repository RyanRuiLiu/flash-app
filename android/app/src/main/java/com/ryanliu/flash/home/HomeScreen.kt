package com.ryanliu.flash.home

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import com.ryanliu.flash.R
import com.ryanliu.flash.penguinlife.PenguinLifeBalanceCard
import com.ryanliu.flash.penguinlife.PenguinLifeBalanceCardViewModel
import com.ryanliu.flash.penguinlife.PenguinLifeWaterCard
import com.ryanliu.flash.penguinlife.PenguinLifeWaterCardViewModel
import com.ryanliu.flash.ui.theme.Tokens

/**
 * 首页：功能卡片列表，卡片可由多个数据源共同提供；下拉刷新各卡片。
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
                            imageVector = Icons.Filled.Tune,
                            contentDescription = stringResource(R.string.settings),
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        PullToRefreshBox(
            isRefreshing = balanceState.isLoading || waterState.isLoading,
            onRefresh = {
                balanceViewModel.refreshOnEntry()
                waterViewModel.refreshOnEntry()
            },
        ) {
            Column(modifier = Modifier.padding(innerPadding)) {
                PenguinLifeBalanceCard(
                    modifier = Modifier.padding(horizontal = Tokens.SpacingLarge),
                )
                PenguinLifeWaterCard(
                    modifier =
                        Modifier
                            .padding(horizontal = Tokens.SpacingLarge)
                            .padding(top = Tokens.SpacingMedium),
                )
            }
        }
    }
}
