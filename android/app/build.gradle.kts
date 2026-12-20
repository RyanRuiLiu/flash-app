import dev.detekt.gradle.extensions.DetektExtension
import java.util.Properties
import org.jlleitschuh.gradle.ktlint.KtlintExtension

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.hilt)
    alias(libs.plugins.ksp)
    alias(libs.plugins.detekt)
    alias(libs.plugins.ktlint)
    alias(libs.plugins.androidx.baselineprofile)
}

// 签名材料（官方模式）：android/ 根 keystore.properties 指向 release.jks，均不入库；
// 文件缺失时 release 回退 debug 签名，仅用于本地开发。
val keystoreProperties =
    Properties().apply {
        val file = rootProject.file("keystore.properties")
        if (file.exists()) file.inputStream().use { load(it) }
    }
val hasReleaseSigning = keystoreProperties.isNotEmpty()

android {
    namespace = "com.ryanliu.flash"
    compileSdk = 37
    compileSdkMinor = 1

    defaultConfig {
        applicationId = "com.ryanliu.flash"
        minSdk = 36
        targetSdk = 37
        versionCode = 5
        versionName = "2.0.0"
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = rootProject.file(keystoreProperties["storeFile"] as String)
                storePassword = keystoreProperties["storePassword"] as String
                keyAlias = keystoreProperties["keyAlias"] as String
                keyPassword = keystoreProperties["keyPassword"] as String
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    lint {
        warningsAsErrors = true
        // GradleDependency / AndroidGradlePluginVersion 是「上游有新版本可选」的提示而非
        // 代码缺陷：其结果随上游发版日期波动（warningsAsErrors 下无新版即绿、发新版即红）。
        // 依赖升级作为独立任务核实后再做，不作为提交门禁。
        disable += "GradleDependency"
        disable += "AndroidGradlePluginVersion"
    }
}

// Kotlin 警告即错误（AGP 内置 Kotlin 的官方 compilerOptions DSL）
kotlin {
    compilerOptions {
        allWarningsAsErrors = true
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.profileinstaller)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.compose.shimmer)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.bundles.androidx.camera)
    implementation(libs.mlkit.barcode.scanning)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.retrofit)
    implementation(libs.retrofit.converter.kotlinx.serialization)
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging.interceptor)
    implementation(libs.alipay.sdk)
    implementation(libs.slf4j.api)
    implementation(libs.logback.android)
    implementation(libs.logstash.logback.encoder)
    implementation(libs.kotlinx.coroutines.slf4j)
    implementation(libs.hilt.android)
    implementation(libs.hilt.navigation.compose)
    ksp(libs.hilt.android.compiler)

    testImplementation(libs.junit4)
    testImplementation(libs.konsist)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)

    baselineProfile(project(":baselineprofile"))
}

// detekt：默认规则之上叠加 detekt.yml（Composable 命名豁免，见 detekt.yml 注释）
configure<DetektExtension> {
    buildUponDefaultConfig = true
    config.setFrom(rootProject.file("detekt.yml"))
}

configure<KtlintExtension> {
    version.set(libs.versions.ktlint.get())
}

baselineProfile {
    saveInSrc = true
}

tasks.named("check") {
    dependsOn("ktlintCheck")
}
