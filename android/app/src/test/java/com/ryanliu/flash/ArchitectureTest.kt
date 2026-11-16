package com.ryanliu.flash

import com.lemonappdev.konsist.api.Konsist
import com.lemonappdev.konsist.api.ext.list.withPackage
import com.lemonappdev.konsist.api.verify.assertFalse
import org.junit.Test

/**
 * 架构规范测试（Konsist）：把分层约定固化为构建门禁。
 *
 * 层依赖约定：
 * - remote 层不依赖 data / session（会话 Holder 等低层共享件在 core）；
 * - session 层不依赖 data；
 * - penguinlife 根包（卡片/编排）与 washer UI 不得 import remote；
 * - home / settings / navigation 不得 import 任一后端的 remote 数据源；
 * - shower home / settings 不得 import source.remote；
 * - xinghuo 根包（设置分区）不得 import remote；
 * - penguinlife / shower / xinghuo 互不依赖。
 */
class ArchitectureTest {
    @Test
    fun `penguinlife remote 层不得依赖 data 与 session`() {
        Konsist
            .scopeFromProduction()
            .files
            .withPackage("com.ryanliu.flash.penguinlife.remote..")
            .assertFalse { file ->
                file.imports.any { import ->
                    import.hasNameStartingWith("com.ryanliu.flash.penguinlife.data") ||
                        import.hasNameStartingWith("com.ryanliu.flash.penguinlife.session")
                }
            }
    }

    @Test
    fun `penguinlife session 层不得依赖 data`() {
        Konsist
            .scopeFromProduction()
            .files
            .withPackage("com.ryanliu.flash.penguinlife.session..")
            .assertFalse { file ->
                file.imports.any { import ->
                    import.hasNameStartingWith("com.ryanliu.flash.penguinlife.data")
                }
            }
    }

    @Test
    fun `penguinlife 根包不得 import remote`() {
        Konsist
            .scopeFromProduction()
            .files
            .withPackage("com.ryanliu.flash.penguinlife")
            .assertFalse { file ->
                file.imports.any { import ->
                    import.hasNameStartingWith("com.ryanliu.flash.penguinlife.remote")
                }
            }
    }

    @Test
    fun `penguinlife washer 包不得 import remote`() {
        Konsist
            .scopeFromProduction()
            .files
            .withPackage("com.ryanliu.flash.penguinlife.washer..")
            .assertFalse { file ->
                file.imports.any { import ->
                    import.hasNameStartingWith("com.ryanliu.flash.penguinlife.remote")
                }
            }
    }

    @Test
    fun `penguinlife scan 包不得 import remote`() {
        Konsist
            .scopeFromProduction()
            .files
            .withPackage("com.ryanliu.flash.penguinlife.scan..")
            .assertFalse { file ->
                file.imports.any { import ->
                    import.hasNameStartingWith("com.ryanliu.flash.penguinlife.remote")
                }
            }
    }

    @Test
    fun `home 包不得 import 后端 remote 数据源`() {
        assertNoBackendRemoteImport("com.ryanliu.flash.home..")
    }

    @Test
    fun `settings 包不得 import 后端 remote 数据源`() {
        assertNoBackendRemoteImport("com.ryanliu.flash.settings..")
    }

    @Test
    fun `navigation 包不得 import 后端 remote 数据源`() {
        assertNoBackendRemoteImport("com.ryanliu.flash.navigation..")
    }

    @Test
    fun `shower home 与 settings 不得 import source remote`() {
        Konsist
            .scopeFromProduction()
            .files
            .withPackage("com.ryanliu.flash.shower.home..")
            .assertFalse { file ->
                file.imports.any { import ->
                    import.hasNameStartingWith("com.ryanliu.flash.shower.data.source.remote")
                }
            }
        Konsist
            .scopeFromProduction()
            .files
            .withPackage("com.ryanliu.flash.shower.settings..")
            .assertFalse { file ->
                file.imports.any { import ->
                    import.hasNameStartingWith("com.ryanliu.flash.shower.data.source.remote")
                }
            }
    }

    @Test
    fun `penguinlife 与 shower 互不依赖`() {
        Konsist
            .scopeFromProduction()
            .files
            .withPackage("com.ryanliu.flash.penguinlife..")
            .assertFalse { file ->
                file.imports.any { import ->
                    import.hasNameStartingWith("com.ryanliu.flash.shower")
                }
            }
        Konsist
            .scopeFromProduction()
            .files
            .withPackage("com.ryanliu.flash.shower..")
            .assertFalse { file ->
                file.imports.any { import ->
                    import.hasNameStartingWith("com.ryanliu.flash.penguinlife")
                }
            }
    }

    @Test
    fun `xinghuo remote 层不得依赖 data`() {
        Konsist
            .scopeFromProduction()
            .files
            .withPackage("com.ryanliu.flash.xinghuo.remote..")
            .assertFalse { file ->
                file.imports.any { import ->
                    import.hasNameStartingWith("com.ryanliu.flash.xinghuo.data")
                }
            }
    }

    @Test
    fun `xinghuo 根包不得 import remote`() {
        Konsist
            .scopeFromProduction()
            .files
            .withPackage("com.ryanliu.flash.xinghuo")
            .assertFalse { file ->
                file.imports.any { import ->
                    import.hasNameStartingWith("com.ryanliu.flash.xinghuo.remote")
                }
            }
    }

    @Test
    fun `xinghuo 与 penguinlife 及 shower 互不依赖`() {
        Konsist
            .scopeFromProduction()
            .files
            .withPackage("com.ryanliu.flash.xinghuo..")
            .assertFalse { file ->
                file.imports.any { import ->
                    import.hasNameStartingWith("com.ryanliu.flash.penguinlife") ||
                        import.hasNameStartingWith("com.ryanliu.flash.shower")
                }
            }
        Konsist
            .scopeFromProduction()
            .files
            .withPackage("com.ryanliu.flash.penguinlife..")
            .assertFalse { file ->
                file.imports.any { import ->
                    import.hasNameStartingWith("com.ryanliu.flash.xinghuo")
                }
            }
        Konsist
            .scopeFromProduction()
            .files
            .withPackage("com.ryanliu.flash.shower..")
            .assertFalse { file ->
                file.imports.any { import ->
                    import.hasNameStartingWith("com.ryanliu.flash.xinghuo")
                }
            }
    }

    /** 主页/设置/导航仅允许依赖各后端的对外入口（卡片、分区、路由），不触达 remote 数据源。 */
    private fun assertNoBackendRemoteImport(packagePattern: String) {
        Konsist
            .scopeFromProduction()
            .files
            .withPackage(packagePattern)
            .assertFalse { file ->
                file.imports.any { import ->
                    import.hasNameStartingWith("com.ryanliu.flash.penguinlife.remote") ||
                        import.hasNameStartingWith("com.ryanliu.flash.shower.data.source.remote") ||
                        import.hasNameStartingWith("com.ryanliu.flash.xinghuo.remote")
                }
            }
    }
}
