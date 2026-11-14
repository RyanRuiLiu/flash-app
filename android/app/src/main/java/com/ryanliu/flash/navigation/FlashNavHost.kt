package com.ryanliu.flash.navigation

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.runtime.Composable
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.ryanliu.flash.home.HomeScreen
import com.ryanliu.flash.settings.SettingsScreen
import kotlinx.serialization.Serializable

/**
 * 首页目的地。
 */
@Serializable
data object Home

/**
 * 设置页目的地。
 */
@Serializable
data object Settings

/**
 * 应用导航宿主：首页与设置页两个目的地。
 *
 * 返回方向的出屏页（设置页）瞬时卸载：出屏页的返回按钮在转场期间不再可触发
 * 第二次 popBackStack——转场期二次弹栈会清空内容树导致全白；入屏动画保留。
 */
@Composable
fun FlashNavHost() {
    val navController = rememberNavController()
    NavHost(
        navController = navController,
        startDestination = Home,
        enterTransition = {
            slideInHorizontally(animationSpec = tween(durationMillis = 200)) { it }
        },
        exitTransition = { fadeOut(animationSpec = tween(durationMillis = 200)) },
        popEnterTransition = {
            slideInHorizontally(animationSpec = tween(durationMillis = 200)) { -it }
        },
        popExitTransition = { ExitTransition.None },
    ) {
        composable<Home> {
            HomeScreen(
                onNavigateToSettings = { navController.navigate(Settings) },
            )
        }
        composable<Settings> {
            SettingsScreen(
                onNavigateBack = { navController.popBackStack() },
            )
        }
    }
}
