// 根构建文件：仅声明插件版本（apply false），不含模块配置。
//
// AGP 9 内置 Kotlin 默认使用其自带的 KGP；按 AGP 官方 release notes 记载的
// 「Upgrade to a higher KGP version」方式，在此显式指定 KGP 版本，
// 使内置 Kotlin 与 compose-compiler 插件（org.jetbrains.kotlin.plugin.compose）使用同一 Kotlin 版本。
buildscript {
    dependencies {
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.4.21")
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.hilt) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.detekt) apply false
    alias(libs.plugins.ktlint) apply false
    alias(libs.plugins.android.test) apply false
    alias(libs.plugins.androidx.baselineprofile) apply false
}
