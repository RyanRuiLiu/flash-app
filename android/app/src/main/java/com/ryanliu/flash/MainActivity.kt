package com.ryanliu.flash

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.WindowCompat
import com.ryanliu.flash.navigation.FlashNavHost
import com.ryanliu.flash.shower.data.ShowerAuthRepository
import com.ryanliu.flash.ui.theme.FlashTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * 应用唯一 Activity：承载 Compose 导航宿主与账号中心授权回跳。
 */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject
    lateinit var authRepository: ShowerAuthRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        WindowCompat.enableEdgeToEdge(window)
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            intent.data?.let { uri -> authRepository.handleAuthorizationRedirect(uri.toString()) }
        }
        setContent {
            FlashTheme {
                FlashNavHost()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.data?.let { uri -> authRepository.handleAuthorizationRedirect(uri.toString()) }
    }
}
