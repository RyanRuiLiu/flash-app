# 架构文档 — Flash Android 端

依据 [arc42](https://arc42.org/) 模板裁剪（Context & Scope、Building Block View、Crosscutting Concepts、Glossary），随项目规模扩展章节。内容仅描述当前实现。

## 1. Context & Scope（上下文与范围）

- 范围：Flash Android 端应用（单 Activity + Jetpack Compose 壳层），个人设备侧载使用
- 外部系统：
  - 胖乖生活 API：登录会话、设备、订单、账户
  - 浴室后台：WSS 实时喷头状态
  - 星火助手：洗衣机辅助数据源（规划中，未接入）

## 2. Building Block View（构建块视图）

- 单模块 `:app`，两层架构：UI 层（Jetpack Compose + ViewModel）→ 数据层（Repository + 数据源），无 domain 层
- 包按数据源划分：`penguinlife/`、`xinghuo/`、`shower/` 各自内聚网络、会话与偏好；`home/`、`settings/` 为页面宿主；`ui/theme/`、`navigation/` 为壳层公共部分
- 依赖方向：数据源包互不依赖，亦不依赖壳层实现；壳层经导航与入口接口消费各数据源
- 依赖注入 Hilt；导航 Navigation Compose 类型安全路由（Home ↔ Settings）；Material 3 静态默认配色跟随系统深浅色

## 3. Crosscutting Concepts（横切概念）

- 转场期导航阻断：目的地生命周期 RESUMED 守卫，出屏页残留交互不触发二次弹栈
- 深色主题：Compose 跟随系统 + `values-night` 深色窗口背景
- 质量门禁：`gradlew build`（Android Lint、单元测试、detekt、ktlint）
- 语言约定：界面文案、注释、文档中文；标识符英文

## 4. Glossary（术语表）

| 术语 | 含义 |
| --- | --- |
| 首页（Home） | 顶部功能卡片流的页面 |
| 设置页（Settings） | 配置平铺展示的页面 |
| 数据源包 | 按后台划分的自洽功能包 |
| 卡片 | 首页的功能展示单元，可聚合多个数据源 |
