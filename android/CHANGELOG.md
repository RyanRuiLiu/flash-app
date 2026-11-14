# Changelog

本文件记录本项目显著变更，格式遵循 [Keep a Changelog](https://keepachangelog.com/zh-CN/1.1.0/)，版本遵循 [SemVer](https://semver.org/lang/zh-CN/)。

## [2.0.0] - 2026-11-14

### Added

- 全新重写的应用壳层：单模块架构，首页与设置页两目的地导航
- Kotlin + Jetpack Compose + Material 3，静态默认配色跟随系统深浅色（含 values-night 深色窗口背景）
- 依赖注入 Hilt；导航 Navigation Compose 类型安全路由
- 质量门禁：Android Lint、ktlint、detekt（默认规则之上豁免 Composable 命名）
- 转场期导航阻断策略：出屏页残留交互不再触发二次弹栈

### Changed

- 由旧版 flash-android 1.0.3 全新重写迁移而来；versionCode 接续为 5，覆盖升级安装
