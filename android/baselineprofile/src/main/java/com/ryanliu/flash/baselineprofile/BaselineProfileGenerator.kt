package com.ryanliu.flash.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import org.junit.Rule
import org.junit.Test

/** 生成冷启动关键用户历程的基线配置文件规则。 */
class BaselineProfileGenerator {
    @get:Rule
    val baselineProfileRule = BaselineProfileRule()

    @Test
    fun startup() =
        baselineProfileRule.collect(
            packageName = TARGET_PACKAGE,
            includeInStartupProfile = true,
        ) {
            startActivityAndWait()
        }

    private companion object {
        const val TARGET_PACKAGE = "com.ryanliu.flash"
    }
}