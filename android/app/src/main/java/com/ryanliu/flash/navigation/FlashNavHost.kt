package com.ryanliu.flash.navigation

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.runtime.Composable
import androidx.lifecycle.Lifecycle
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.ryanliu.flash.home.HomeScreen
import com.ryanliu.flash.penguinlife.scan.PenguinLifeScanScreen
import com.ryanliu.flash.penguinlife.washer.PenguinLifeWasherScreen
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
 * 扫一扫目的地。
 */
@Serializable
data object Scan

/**
 * 洗衣机详情页目的地。
 */
@Serializable
data class Washer(
    val goodsId: String,
    val deviceName: String,
)

/**
 * 仅当当前目的地生命周期处于 RESUMED（转场已结束）时执行导航操作。
 *
 * 转场进行中出屏页仍留在组合树内，其可点击控件（如返回按钮）残留交互；
 * 该窗口内的二次导航/弹栈会清空内容树导致全白，故予以阻断。
 */
private fun NavHostController.performIfResumed(action: NavHostController.() -> Unit) {
    if (currentBackStackEntry?.lifecycle?.currentState == Lifecycle.State.RESUMED) {
        action()
    }
}

/**
 * 应用导航宿主：顶级页面间瞬时切换；详情页（洗衣机/扫一扫）自右滑入覆盖首页，
 * 返回方向出屏页瞬时卸载（防转场期二次弹栈）。
 */
@Composable
fun FlashNavHost() {
    val navController = rememberNavController()
    NavHost(
        navController = navController,
        startDestination = Home,
        enterTransition = { EnterTransition.None },
        exitTransition = { ExitTransition.None },
        popEnterTransition = { EnterTransition.None },
        popExitTransition = { ExitTransition.None },
    ) {
        composable<Home> {
            HomeScreen(
                onNavigateToSettings = { navController.performIfResumed { navigate(Settings) } },
                onNavigateToScan = { navController.performIfResumed { navigate(Scan) } },
                onOpenWasher = { goodsId, deviceName ->
                    navController.performIfResumed { navigate(Washer(goodsId, deviceName)) }
                },
            )
        }
        composable<Settings> {
            SettingsScreen(
                onNavigateBack = { navController.performIfResumed { popBackStack() } },
            )
        }
        composable<Scan>(
            enterTransition = { detailEnter() },
        ) {
            PenguinLifeScanScreen(
                onBack = { navController.performIfResumed { popBackStack() } },
                onOpenWasher = { goodsId, deviceName ->
                    navController.performIfResumed {
                        navigate(Washer(goodsId, deviceName)) {
                            popUpTo<Scan> { inclusive = true }
                        }
                    }
                },
            )
        }
        composable<Washer>(
            enterTransition = { detailEnter() },
        ) { entry ->
            val route = entry.toRoute<Washer>()
            PenguinLifeWasherScreen(
                goodsId = route.goodsId,
                deviceName = route.deviceName,
                onNavigateBack = { navController.performIfResumed { popBackStack() } },
            )
        }
    }
}

/** 详情页进场：自右滑入。 */
private fun detailEnter() =
    slideInHorizontally(animationSpec = tween(durationMillis = 200)) { fullWidth -> fullWidth }
