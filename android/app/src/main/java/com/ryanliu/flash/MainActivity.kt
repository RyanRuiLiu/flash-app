package com.ryanliu.flash

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.ryanliu.flash.navigation.FlashNavHost
import com.ryanliu.flash.ui.theme.FlashTheme
import dagger.hilt.android.AndroidEntryPoint

/**
 * 应用唯一 Activity：承载 Compose 导航宿主。
 */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    /**
     * 导航状态由 rememberNavController 自行保存，此处无需恢复额外状态。
     */
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            FlashTheme {
                FlashNavHost()
            }
        }
    }
}
