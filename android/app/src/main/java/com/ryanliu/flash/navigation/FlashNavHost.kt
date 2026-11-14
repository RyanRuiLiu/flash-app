package com.ryanliu.flash.navigation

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
 */
@Composable
fun FlashNavHost() {
    val navController = rememberNavController()
    NavHost(navController = navController, startDestination = Home) {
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
