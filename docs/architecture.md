# 架构文档 — Flash Android 端

依据 [arc42](https://arc42.org/) 模板裁剪（Context & Scope、Building Block View、Crosscutting Concepts、Glossary），随项目规模扩展章节。内容仅描述当前实现。

## 1. Context & Scope（上下文与范围）

- 范围：Flash Android 端应用（单 Activity + Jetpack Compose 壳层），个人设备侧载使用
- 外部系统：
  - 胖乖生活 API：登录会话、设备、订单、账户、支付
  - 星火助手 API：账密登录、常用设备绑定 / 选择、截取模式支付链会话 token
  - NTU Shower 后端：喷头现态与实时推送（`GET /api/v1/doors`、`WS /api/v1/stream`）、分配 / 结算 / 释放 / 水控板直控命令
  - Ryan Liu 账号中心：OAuth 2.0 公共客户端（Application 内部名 `app-flash-app`，显示名 `Flash`；Authorization Code + PKCE S256，回调采用 RFC 8252 §7.1 私有协议，访问令牌受众绑定 NTU Shower API）

## 2. Building Block View（构建块视图）

- 单模块 `:app`，按层与数据源划分包：
  - `core/security/`：共享加解密（Android Keystore AES-256-GCM，按模块 keyAlias 隔离）
  - `core/network/`：全局网络状态源（默认网络对象与互联网验证位状态、丢失→恢复跃迁事件）
  - `core/washerpay/`：洗衣机支付链 token 契约（截取模式由星火侧实现）
  - `penguinlife/`：胖乖生活域——`remote/`（Retrofit 网关）、`session/`（会话存储）、`data/`（仓库与领域逻辑，含 `washer/`）、`washer/`、`scan/`（扫码识别与放行）与根包（UI 与编排）、`payment/`、`di/`
  - `shower/`：浴室域——`data/`（账号会话、凭据与仓库，`source/remote|local` 数据源）、`home/`（状态卡与协调器）、`settings/`、`di/`
  - `xinghuo/`：星火助手域——`remote/`、`data/`（登录、设置、设备绑定与会话 token）、`di/`
  - `penguinlife/core/`：会话模型与内存 SSOT（低层共享件，remote 可依赖）
  - `home/`、`settings/`、`navigation/`：页面宿主与路由；`ui/`：主题与共享组件
- 分层规则由 Konsist 测试固化（`app/src/test/.../ArchitectureTest.kt`）：remote 不依赖 data/session；session 不依赖 data；UI 包不 import remote；home/settings/navigation 不触达后端 remote 数据源；两数据源域互不依赖
- 依赖注入 Hilt；导航 Navigation Compose 类型安全路由（Home ↔ Settings ↔ Scan ↔ Washer）；Material 3 静态配色跟随系统深浅色

## 3. Crosscutting Concepts（横切概念）

- 转场期导航阻断：目的地生命周期 RESUMED 守卫，出屏页残留交互不触发二次弹栈
- 深色主题：Compose 跟随系统 + `values-night` 深色窗口背景
- 日志：SLF4J + Logback JSON 本地文件（单文件 100 MB、保留 30 天、总量 1 GB），字段遵循 ECS（编码器全局输出 `service.name`，`app-start` 附加 `service.version`），业务事件经 OperationTrace 记录（`trace.id`、`event.*`、`error.*`），容错解析与解密失败须落 failure，用户提示在展示出口记录 `user-message` 事件；HTTP 经 OkHttp HttpLoggingInterceptor 记录（业务与认证请求统一 BODY，记录请求/响应行、头与正文，不脱敏请求头，所有构建），浴室 WSS 帧经 `OkHttp-WSS` logger 完整记录正文与二进制内容；失败路径必须落日志或向用户提示
- 错误处理：取消异常必须向上传播；DataStore 写失败向用户提示；错误文案单一来源
- 错误文案二元分类：业务失败透传服务端原文；传输失败（DNS/超时/无业务体 HTTP/解析）统一「网络异常，请稍后重试」
- 网络切换自愈：`core/network/NetworkWatcher` 单点注册默认网络回调，状态以 `activeNetwork` 与其 `NET_CAPABILITY_VALIDATED` 实时查询为准（回调仅作重算触发，跃迁判定不依赖回调到达顺序；WiFi 已连未验证的僵尸期按不可用处理）。主页胖乖卡片收集验证位状态刷新，浴室 WSS 收集默认网络对象变更重建（TCP 连接不跨网络存活）；消费方以各自的进行中守卫合并抖动
- 首页刷新所有权：余额、饮水、洗衣机与浴室卡片不自启刷新；首页可见、登录水合、回前台、网络恢复与下拉刷新统一由首页编排，各卡刷新保持单飞合并；冷启动已登录仅由首页可见触发一次，下拉刷新等待全部卡片完成。网络并发沿用各平台默认值
- 浴室实时状态单一快照：连接、设备在线、喷头、时钟偏差、首屏完成、引导进行中与失败字段在同一不可变快照内原子发布，首页展示阶段由同一快照推导。WSS 连接生命周期、超时、退避重连与 waiter 完成由实时数据源独占，任一终态 waiter 恰好完成一次；`RefreshExecutor` 对浴室引导显式声明不重试，健康会话权威快照核对允许传输重试
- 凭据安全：敏感字段经共享加解密后落 Preferences DataStore；浴室接口以 Bearer 携带 Ryan Liu 账号中心访问令牌，401 时经刷新令牌轮换换取新令牌并重试原请求一次，刷新失败清除本地会话；授权回跳由 `MainActivity` 转交认证仓库，校验回调地址、RFC 9207 `iss` 与 state 后完成令牌交换
- 截取模式：星火 `machine/select` 会话 token 注入胖乖支付链；每页会话领取一次（测价任务补缺失领取，未绑定自动绑定），测价与渠道随选择补缺失缓存，确认复用缓存直达建单，建单失败或会话失效后重新领取
- 质量门禁：`gradlew build`（Android Lint、单元测试含 Konsist 架构测试、detekt、ktlint）
- 语言约定：界面文案、注释、文档中文；标识符英文

## 4. Glossary（术语表）

| 术语 | 含义 |
| --- | --- |
| 首页（Home） | 顶部功能卡片流的页面 |
| 设置页（Settings） | 配置平铺展示的页面 |
| 数据源域 | 按后台划分的自洽功能包（penguinlife / shower / xinghuo） |
| 卡片 | 首页的功能展示单元，可聚合多个数据源 |
| 水控板直控 | 绕过会话直接对水控板授权出水 / 断水的命令域 |
| 截取模式 | 用星火分配的设备会话 token 走胖乖支付链，按该会话的券与积分下单 |
| 账号中心 | Ryan Liu 账号中心，浴室模块的 OAuth 2.0 授权服务器与账号身份来源 |
