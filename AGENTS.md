# AGENTS.md — Flash

面向 AI 编码代理的仓库级工作约定，适用于仓库内全部工作。平台特定约定在对应目录的 AGENTS.md 中（就近优先）：Android 端见 [android/AGENTS.md](android/AGENTS.md)，iOS 端见 [ios/AGENTS.md](ios/AGENTS.md)。人类读者请看 [README.md](README.md)。

## 项目概述

- 本仓库为 Flash 产品仓库：现有 `android/`（Android 端应用工程）与 `ios/`（iOS 端应用工程）；新增平台时按惯例创建新的顶级目录
- 个人自用项目，实现倾向轻量；界面文案、代码注释、文档使用中文，代码标识符使用英文

## 工作流

- 每次代码变更：构建门禁通过后提交（Conventional Commits），并自动安装到调试设备（平台与设备信息见 android/AGENTS.md，用户已授权）
- 同类问题适用同一既定解法；变更既定做法须经用户同意
