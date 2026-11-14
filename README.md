# Flash

个人自用的跨平台工具集，主张轻量极速。

## 仓库结构

| 目录 | 内容 |
| --- | --- |
| `android/` | Android 端（Kotlin + Jetpack Compose），应用展示名 Flash |
| `windows/` | Windows 端（规划中，尚未创建） |

## Android 端

### 环境要求

- JDK 21
- Android SDK 37（compileSdk / targetSdk 37，minSdk 36）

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

产出签名 APK 于 `android/app/build/outputs/apk/release/`，侧载安装。签名材料为本机文件 `keystore.properties` 与 `release.jks`（不入库）。

## 开发约定

见 [AGENTS.md](AGENTS.md)；变更记录见 [android/CHANGELOG.md](android/CHANGELOG.md)。
