# Flash

个人自用的工具集（Android 与 iOS）：集成胖乖生活（洗衣机控制、饮水、账户）与浴室状态等功能，主张轻量极速。

## 仓库结构

| 目录 | 内容 |
| --- | --- |
| `android/` | Android 端应用工程（Kotlin + Jetpack Compose） |
| `ios/` | iOS 端应用工程（Swift + SwiftUI） |

## 快速开始

### 环境要求

- JDK 17 及以上（Android Gradle Plugin 9.5 最低要求 JDK 17；本机验证版本为 JDK 25）
- Android SDK 37（compileSdk 37.1）

### 构建与门禁

```powershell
cd android
gradlew build
```

`build` 覆盖全量变体构建、Android Lint、单元测试、detekt、ktlint。

### 发布

```powershell
cd android
gradlew assembleRelease
```

产出签名 APK 于 `android/app/build/outputs/apk/release/`，侧载安装。签名材料为本机文件 `keystore.properties` 与 `release.jks`，不入库。

### iOS 端构建与测试

需 macOS + Xcode 26（移植范围与命令见 [ios/AGENTS.md](ios/AGENTS.md)）：

```bash
cd ios
pod install
xcodebuild build-for-testing \
  -workspace Flash.xcworkspace \
  -scheme Flash \
  -configuration Debug \
  -destination 'generic/platform=iOS Simulator' \
  CODE_SIGNING_ALLOWED=NO
```

无 macOS 环境时，推送涉及 `ios/` 的 `main` 分支变更由 GitHub Actions 工作流 `.github/workflows/ios.yml` 在 macOS runner 上执行同等构建与单元测试，并将未签名真机 IPA 上传为工作流产物。版本发布使用带平台前缀的 SemVer 不可变标签（当前为 `ios-v2.0.0+6`，Git annotated tag）：推送 `ios-v*` 标签时工作流创建正式 GitHub Release 并上传 `Flash-ios-unsigned.ipa`，最新正式版可从 `releases/latest/download/Flash-ios-unsigned.ipa` 下载。

### iOS 真机安装（无 Mac）

未签名 IPA 需在 Windows 上使用个人 Apple ID 重签后侧载，免费证书有效期 7 天：

1. 从本仓库 Releases 页下载最新正式版资产 `Flash-ios-unsigned.ipa`。
2. Windows 安装 Apple Devices（Microsoft Store）与爱思助手或 Sideloadly，USB 连接 iPhone（需 iOS 26 及以上）并信任电脑。
3. 在 iPhone「设置 → 隐私与安全性 → 开发者模式」开启开发者模式并按提示重启。
4. 用爱思助手「工具箱 → IPA 签名 → 使用 Apple ID 签名」或 Sideloadly 选择该 IPA 与 Apple ID 完成签名并安装。
5. 首次打开前在 iPhone「设置 → 通用 → VPN 与设备管理」信任对应开发者证书；7 天到期后重复步骤 4 重新签名安装。

## 维护

个人项目，由 Ryan Liu 开发维护，不接收外部贡献。

## 相关文档

- [AGENTS.md](AGENTS.md)：AI 协作约定（Android 端：[android/AGENTS.md](android/AGENTS.md)；iOS 端：[ios/AGENTS.md](ios/AGENTS.md)）
- [docs/architecture.md](docs/architecture.md)：架构文档（arc42 裁剪模板，当前描述 Android 端）
- [android/CHANGELOG.md](android/CHANGELOG.md)：Android 端变更记录
- [ios/CHANGELOG.md](ios/CHANGELOG.md)：iOS 端变更记录
