# Flash

个人自用的工具集（Android 与 iOS）：集成胖乖生活（洗衣机控制、饮水、账户）与浴室状态等功能，主张轻量极速。

## 仓库结构

| 目录 | 内容 |
| --- | --- |
| `android/` | Android 端应用工程（Kotlin + Jetpack Compose） |
| `ios/` | iOS 端应用工程（Swift + SwiftUI） |

## 快速开始

### 环境要求

- JDK 21
- Android SDK 37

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

需 macOS + Xcode 26（当前首阶段移植范围与命令见 [ios/AGENTS.md](ios/AGENTS.md)）：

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

无 macOS 环境时，推送涉及 `ios/` 的变更由 GitHub Actions 工作流 `.github/workflows/ios.yml` 在 macOS runner 上执行同等构建与单元测试。

## 维护

个人项目，由 Ryan Liu 开发维护，不接收外部贡献。

## 相关文档

- [AGENTS.md](AGENTS.md)：AI 协作约定（Android 端：[android/AGENTS.md](android/AGENTS.md)；iOS 端：[ios/AGENTS.md](ios/AGENTS.md)）
- [docs/architecture.md](docs/architecture.md)：架构文档（arc42 裁剪模板，当前描述 Android 端）
- [android/CHANGELOG.md](android/CHANGELOG.md)：Android 端变更记录
- [ios/CHANGELOG.md](ios/CHANGELOG.md)：iOS 端变更记录
