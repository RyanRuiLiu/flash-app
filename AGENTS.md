# AGENTS.md — Flash

面向 AI 编码代理的仓库工作约定。人类读者请看 [README.md](README.md)。

## 项目概述

- 本仓库为 Flash 产品仓库：`android/` 为 Android 端应用工程；新增平台时按惯例创建新的顶级目录
- 个人自用项目，实现倾向轻量；界面文案、代码注释、文档使用中文，代码标识符使用英文
- 旧仓库 `flash-android/` 已归档：仅其逆向协议知识（接口、签名、指令链）与 `integration/penguin-life/docs/` 文档可作为技术参考；其代码结构与设计不作为参考

## 构建与命令（在 `android/` 目录执行）

| 命令 | 用途 |
| --- | --- |
| `gradlew build` | 全量门禁：变体构建 + Android Lint + 单元测试 + detekt + ktlint |
| `gradlew assembleRelease` | 发布 APK（release 签名） |
| `gradlew ktlintFormat` | 格式自动修复 |

- 签名材料：`android/keystore.properties` + `android/release.jks`（本机文件，绝不入库）
- 每次代码变更：构建门禁通过后提交（Conventional Commits），并自动安装到调试设备 `192.168.1.3:40721`（用户已授权）

## 代码风格与结构

- 单模块 `:app`，两层架构（UI 层 → 数据层），无 domain 层
- 包按数据源划分：`home/`、`settings/`、`penguinlife/`、`xinghuo/`、`shower/`，新增后台即新增包；`ui/theme/` 与 `navigation/` 为壳层公共部分
- 依赖注入 Hilt；导航 Navigation Compose 类型安全路由；UI 为 Material 3，静态默认配色跟随系统深浅色
- 转场期间导航与弹栈操作经 RESUMED 守卫阻断（防出屏页残留交互清空内容树）

## 安全事项

- 签名材料与 `local.properties` 绝不提交
- 不绕过任何质量门禁

## 协作规则

- 技术选择依据优先级：用户当前指示 > 项目既有惯例 > 官方文档 > 默认习惯；无标准可依时请求用户决策
- 「主流做法」仅指官方文档记载的正式写法与推荐写法；版本经官方发布渠道核实，预发布版本须经用户同意
- 陈述技术结论区分依据等级：官方文档原文 / 项目既有惯例 / 推断（推断显式标注）
- 注释只写意图与理由；禁止变更记录、调试记录、作者标识、被注释掉的代码；无把握的注释不添加
- 禁止占位实现、模拟数据、fallback、workaround、为未来需求引入抽象
- 引入第三方依赖前，确认其为对应领域的标准方案或官方推荐方案，并经用户同意
- 修复缺陷前，先以一句话陈述根因
- 新建文档、目录或文件类型，或存在多种可行方案且标准无法唯一确定时：停止并请求用户决策（含问题、候选方案、出处、推荐及理由）
