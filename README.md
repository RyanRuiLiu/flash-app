# Flash

个人自用的 Android 工具集：集成胖乖生活（洗衣机控制、饮水、账户）与浴室状态等功能，主张轻量极速。

## 仓库结构

| 目录 | 内容 |
| --- | --- |
| `android/` | Android 端应用工程（Kotlin + Jetpack Compose） |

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

## 维护

个人项目，由 Ryan Liu 开发维护，不接收外部贡献。

## 相关文档

- [AGENTS.md](AGENTS.md)：AI 协作约定（Android 端：[android/AGENTS.md](android/AGENTS.md)）
- [android/docs/architecture.md](android/docs/architecture.md)：Android 端架构文档（arc42 裁剪模板）
- [android/CHANGELOG.md](android/CHANGELOG.md)：变更记录
