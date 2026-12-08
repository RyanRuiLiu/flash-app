# AGENTS.md — Android 端

本文件为 Android 端工作约定，与根 [AGENTS.md](../AGENTS.md) 配套，编辑 `android/` 内文件时以本文件优先（就近规则）。人类读者请看 [README.md](../README.md) 与 [CHANGELOG.md](CHANGELOG.md)。

## 构建与命令（在 `android/` 目录执行）

| 命令 | 用途 |
| --- | --- |
| `gradlew build` | 全量门禁：变体构建 + Android Lint + 单元测试 + detekt + ktlint |
| `gradlew assembleRelease` | 发布 APK（release 签名） |
| `gradlew ktlintFormat` | 格式自动修复 |

- 签名材料：`android/keystore.properties` + `android/release.jks`（本机文件，绝不入库）
- 每次代码变更：构建门禁通过后提交，并自动安装到调试设备（用户已授权）。调试构建（`com.ryanliu.flash.debug`，含本地 SLF4J/Logback JSON 日志与 HTTP 日志）为装机默认变体，用于真机验证与 logcat 追溯：

```powershell
adb -s <设备序列号> install -r app/build/outputs/apk/debug/app-debug.apk
```

## 代码风格与结构

- 单模块 `:app`，分层架构（UI 层 → 数据层），无 domain 层
- 包按数据源划分：`home/`、`settings/`、`penguinlife/`、`shower/`、`xinghuo/`，新增后台即新增包；`core/security/` 为跨数据源共享加解密，`core/washerpay/` 为跨模块契约接口（洗衣机支付链 token 提供）；`ui/` 与 `navigation/` 为壳层公共部分
- 分层规则由 Konsist 测试固化（`app/src/test/.../ArchitectureTest.kt`），新增依赖前先跑 `gradlew build` 验证
- 依赖注入 Hilt；导航 Navigation Compose 类型安全路由；UI 为 Material 3，静态默认配色跟随系统深浅色
- 日志：SLF4J + Logback JSON 本地文件（单文件 2 MB、保留 30 天、总量 100 MB）；禁止 Timber、`android.util.Log`、`println`；所有模块操作经 `OperationTrace` 记录开始/结果事件，字段使用 ECS（`trace.id`、`service.name`、`event.category`、`event.action`、`event.outcome`、`error.message`），动作名沿用既有 kebab-case（如 `app-start`、`water-open`）；HTTP 仅记录方法与状态元数据，不记录请求体
- 转场期间导航与弹栈操作经 RESUMED 守卫阻断（防出屏页残留交互清空内容树）
- `CHANGELOG.md` 按版本记录面向使用者的显著变更（Keep a Changelog + SemVer）
