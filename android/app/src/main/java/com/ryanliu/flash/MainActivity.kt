package com.ryanliu.flash

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.WindowCompat
import com.ryanliu.flash.navigation.FlashNavHost
import com.ryanliu.flash.ui.theme.FlashTheme
import dagger.hilt.android.AndroidEntryPoint

/**
 * 应用唯一 Activity：承载 Compose 导航宿主。
 */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        WindowCompat.enableEdgeToEdge(window)
        super.onCreate(savedInstanceState)
        setContent {
            FlashTheme {
                FlashNavHost()
            }
        }
    }
}
