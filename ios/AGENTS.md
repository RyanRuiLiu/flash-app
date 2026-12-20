# AGENTS.md — iOS 端

本文件为 iOS 端工作约定，与根 [AGENTS.md](../AGENTS.md) 配套，编辑 `ios/` 内文件时以本文件优先（就近规则）。人类读者请看 [README.md](../README.md) 与 [CHANGELOG.md](CHANGELOG.md)。

## 构建与命令（在 `ios/` 目录执行，需 macOS + Xcode 26）

| 命令 | 用途 |
| --- | --- |
| `pod install` | 安装 CocoaPods 依赖（AlipaySDK-iOS），生成 `Flash.xcworkspace` |
| `xcodebuild build-for-testing -workspace Flash.xcworkspace -scheme Flash -configuration Debug -destination 'generic/platform=iOS Simulator' CODE_SIGNING_ALLOWED=NO` | 构建门禁：应用与单元测试 bundle 编译 |
| `xcodebuild test-without-building -workspace Flash.xcworkspace -scheme Flash -configuration Debug -destination 'platform=iOS Simulator,name=iPhone 17' CODE_SIGNING_ALLOWED=NO` | 运行单元测试（模拟器名称以本机可用设备为准） |

- 无 macOS 环境时经 GitHub Actions 工作流 `.github/workflows/ios.yml`（`macos-26-intel` runner）执行同等门禁
- 发布：版本号取 `MARKETING_VERSION` 与 `CURRENT_PROJECT_VERSION`（当前 2.0.0+9）；在 `main` 的发布提交创建 annotated 标签 `ios-v<version>+<build>` 并推送，工作流仅在 `ios-v*` 标签推送且构建与单测通过后创建正式 GitHub Release 并上传 `Flash-ios-unsigned.ipa`；普通分支推送仅上传 Actions 工作流产物
- 签名与开发团队不入库，真机安装需在 Xcode 中配置签名

## 代码风格与结构

- 单应用 target `Flash` + 测试 target `FlashTests`；分层与 Android 对齐（UI 层 → 数据层，无 domain 层）
- 目录划分：`App/`（入口、依赖容器、路由）、`Core/`（日志、存储、加解密、网络）、`PenguinLife/`（`Remote/`、`Core/`、`Session/`、`Data/`、`Payment/`、`Scan/`、`Washer/`）、`Xinghuo/`（`Remote/`、`Core/`、`Data/`、`Settings/`）、`Shower/`（`Data/`、`Home/`、`Settings/`）、`Home/`、`Settings/`、`UI/`（`Theme/`、`Components/`）、`Assets.xcassets`；`Config/` 放 Info.plist 与桥接头文件
- 工程文件 `Flash.xcodeproj` 手写维护，采用 Xcode 26 同步文件夹组（`PBXFileSystemSynchronizedRootGroup`）；新增源文件直接放入对应目录，不修改工程文件
- 依赖：除官方 `AlipaySDK-iOS`（CocoaPods，版本锁定 15.8.30）外不引第三方库；网络用 `URLSession`（浴室实时通道用 `URLSessionWebSocketTask`），JSON 用 `JSONDecoder`，加解密用 `CryptoKit` + Keychain，偏好用 `UserDefaults`，扫码用 AVFoundation
- 最低系统 iOS 26.0，iPhone 专用、竖屏；Bundle ID `com.ryanliu.flash`（测试 target `com.ryanliu.flash.tests`）；支付宝回调 URL Scheme `flash`，浴室 OAuth 回调 URL Scheme `com.ryanliu.flash`（回跳地址 `com.ryanliu.flash:/oauth2redirect`）
- 界面为 SwiftUI，遵循 Apple 平台原生规范：页面使用系统导航栏与返回手势；设置页使用 `Form`，洗衣机页使用分组 `List` 与底部安全区操作栏；输入、开关、选择、确认弹层、空状态、加载与权限引导优先使用原生控件与语义样式（Dynamic Type 语义字体、系统语义色）。设计令牌与通用组件位于 `UI/Theme/`、`UI/Components/`，命名使用 iOS 语义（如 `label`、`secondaryLabel`、`accent`、`cardBackground`）；仅在系统控件无法表达交互（浴室喷头圆环、扫码取景）时自建组件
- 日志：与 Android 同一 ECS JSON 行文件契约，位于应用私有目录 `Flash/logs/flash.log`（单文件 100 MB、保留 30 天、总量 1 GB）；业务日志一律经 `OperationTrace`（`event.action` 为 kebab-case，`event.category` 仅取 `process`、`network`、`database`），logger 名用类短名；用户提示在展示出口记录 `user-message` 事件
- 文案、注释、文档使用中文；代码标识符使用英文
- `CHANGELOG.md` 按版本记录面向使用者的显著变更（Keep a Changelog + SemVer）

## 移植范围

已与 Android 端对齐的模块：

- 胖乖生活：登录（验证码 / Token 导入 / 退出登录）、首页洗衣机状态卡与扫码入口卡、设备二维码扫码（洗衣机直进选程序页，饮水机直接开阀）、洗衣机选程序与支付链路（含星火截取模式）、首页账户余额卡、饮水统计卡片、设备控制卡（三设备格开停出水与结算）、设置页胖乖生活分区
- 星火助手：设置页分区（启用开关与账密登录，登录后显示账号与 Token，登录信息密文存储）；开启后洗衣机支付链走星火池会话
- 浴室：首页浴室状态卡（WSS 实时喷头环、按状态着色，点击分配 / 结算支持多账号并行，长按卡片开关今晚延长服务）、设置页分区（Ryan Liu 账号 OAuth 2.0 Authorization Code + PKCE 登录与退出、账号 ID 点击复制、多组账密增删与排序，登录信息与凭据密文存储）
- 壳层：全局网络监视（默认网络变更回调驱动首页卡片刷新与浴室实时连接重建）、前后台切换自动刷新、本地日志、下拉刷新、Toast 通道

后续阶段：Android 端桌面快捷方式（多多买菜身份码）暂无 iOS 等价实现