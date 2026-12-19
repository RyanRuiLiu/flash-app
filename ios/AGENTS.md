# AGENTS.md — iOS 端

本文件为 iOS 端工作约定，与根 [AGENTS.md](../AGENTS.md) 配套，编辑 `ios/` 内文件时以本文件优先（就近规则）。人类读者请看 [README.md](../README.md) 与 [CHANGELOG.md](CHANGELOG.md)。

## 构建与命令（在 `ios/` 目录执行，需 macOS + Xcode 26）

| 命令 | 用途 |
| --- | --- |
| `pod install` | 安装 CocoaPods 依赖（AlipaySDK-iOS），生成 `Flash.xcworkspace` |
| `xcodebuild build-for-testing -workspace Flash.xcworkspace -scheme Flash -configuration Debug -destination 'generic/platform=iOS Simulator' CODE_SIGNING_ALLOWED=NO` | 构建门禁：应用与单元测试 bundle 编译 |
| `xcodebuild test-without-building -workspace Flash.xcworkspace -scheme Flash -configuration Debug -destination 'platform=iOS Simulator,name=iPhone 17' CODE_SIGNING_ALLOWED=NO` | 运行单元测试（模拟器名称以本机可用设备为准） |

- 无 macOS 环境时经 GitHub Actions 工作流 `.github/workflows/ios.yml`（`macos-26-intel` runner）执行同等门禁
- 签名与开发团队不入库，真机安装需在 Xcode 中配置签名

## 代码风格与结构

- 单应用 target `Flash` + 测试 target `FlashTests`；分层与 Android 对齐（UI 层 → 数据层，无 domain 层）
- 目录划分：`App/`（入口、依赖容器、路由）、`Core/`（日志、存储、加解密、网络）、`PenguinLife/`（`Remote/`、`Core/`、`Session/`、`Data/`、`Payment/`、`Scan/`、`Washer/`）、`Home/`、`Settings/`、`UI/`（`Theme/`、`Components/`）、`Assets.xcassets`；`Config/` 放 Info.plist 与桥接头文件
- 工程文件 `Flash.xcodeproj` 手写维护，采用 Xcode 26 同步文件夹组（`PBXFileSystemSynchronizedRootGroup`）；新增源文件直接放入对应目录，不修改工程文件
- 依赖：除官方 `AlipaySDK-iOS`（CocoaPods，版本锁定 15.8.30）外不引第三方库；网络用 `URLSession`，JSON 用 `JSONDecoder`，加解密用 `CryptoKit` + Keychain，偏好用 `UserDefaults`，扫码用 AVFoundation
- 最低系统 iOS 26.0，iPhone 专用、竖屏；Bundle ID `com.ryanliu.flash`（测试 target `com.ryanliu.flash.tests`），支付宝回调 URL Scheme `flash`
- 界面为 SwiftUI，设计令牌与通用组件在 `UI/Theme/`、`UI/Components/`；页面顶栏统一用 `FlashTopBar` 并隐藏系统导航栏
- 日志：与 Android 同一 ECS JSON 行文件契约，位于应用私有目录 `Flash/logs/flash.log`（单文件 100 MB、保留 30 天、总量 1 GB）；业务日志一律经 `OperationTrace`（`event.action` 为 kebab-case，`event.category` 仅取 `process`、`network`、`database`），logger 名用类短名；用户提示在展示出口记录 `user-message` 事件
- 文案、注释、文档使用中文；代码标识符使用英文
- `CHANGELOG.md` 按版本记录面向使用者的显著变更（Keep a Changelog + SemVer）

## 首阶段范围

- 已移植：胖乖生活登录（验证码 / Token 导入 / 退出登录）、首页洗衣机状态卡与扫码入口卡、设备二维码扫码、洗衣机选程序与支付链路、设置页胖乖生活分区
- 后续阶段：饮水机、浴室、星火助手、余额与饮水统计；设置页的浴室与星火分区；设备控制卡的水机格；扫码匹配到饮水机时提示暂不支持