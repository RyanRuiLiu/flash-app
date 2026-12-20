# iOS 端代码逻辑自查记录

> 说明：本文记录首次移植阶段（2026-12-20）的自查与修复结果，属于历史快照；其中组件名称、色板名称与界面实现已在后续原生界面重构中调整，当前约定以 [AGENTS.md](AGENTS.md) 与 [CHANGELOG.md](CHANGELOG.md) 为准。

## 一、目的与原则

- 目标：对 `ios/Flash` 全部源码（117 个 Swift 文件，按物理行统计 17,837 行）逐个文件、逐项逻辑进行自查，核对对外可见行为（文案、校验、状态流转、交互结果、数据展示）与 Android 端的一致性，并检查内部实现是否符合 iOS 平台惯例。
- 依据等级：官方规范原文 / 项目既有惯例 / Android 源码对照 / 推断。无法由源码与测试直接确认的结论标注为“推断”或“待实机验证”。
- 变更范围：第一阶段仅完成静态自查与记录；第二阶段按用户“全部修复、反复核查官方文档、再次循环自查”的指示完成修复与回归验证（见第七节）。
- 审查日期：2026-12-20（夜间自查）。

## 二、审查方法

1. 以文件为单位通读源码，记录职责、关键分支、状态迁移、并发与取消语义、错误分类、用户文案与边界条件。
2. 对涉及用户可见行为或协议契约的逻辑，对照 `android/app/src/main/java/com/ryanliu/flash/**` 的对应实现与文案。
3. 缺陷分级：
   - `P0`：崩溃、数据损坏、核心功能不可用。
   - `P1`：用户可见行为错误、竞态导致状态错乱、隐私数据展示异常、与 Android 可见行为不一致。
   - `P2`：边界条件、可访问性、诊断日志或低概率稳定性问题。
   - `R`：风险观察项（当前路径无直接触发条件，或依赖外部环境/服务端数据形态）。
4. 测试侧自查：对 `ios/FlashTests` 38 个文件逐项核对测试主题与覆盖缺口；测试用例数量按 `func test` 静态统计。
5. 验证边界：当前主机为 Windows，无 Swift/Xcode 工具链；本次未在本机执行编译、单测或真机运行，以下结论均基于源码通读、测试文件静态检查与 Android 源码对照。

## 三、总体进度

| 模块 | 文件数 | 物理行数 | 状态 |
|---|---:|---:|---|
| Core（日志、网络、安全、存储） | 6 | 928 | 已完成 |
| App（装配、生命周期、路由） | 3 | 448 | 已完成 |
| Home / Settings（首页、设置壳层与胖乖生活设置） | 4 | 779 | 已完成 |
| UI（主题与通用组件） | 5 | 485 | 已完成 |
| PenguinLife（胖乖生活） | 57 | 9,200 | 已完成 |
| Xinghuo（星火助手） | 17 | 1,283 | 已完成 |
| Shower（浴室） | 25 | 4,714 | 已完成 |
| FlashTests（38 个测试文件，含 3 个支撑文件） | 38 | 6,706 | 已完成（静态核查） |
| 合计 | 117 个源码文件 + 38 个测试文件 | 24,543 | — |

测试函数静态统计：38 个文件中 35 个为测试用例文件、3 个为支撑文件；共 326 个 `func test` 用例。前次交付时测试统计为 324 项，差值为外部提交 `d2f5c50` 后新增用例；本次未重新执行 CI，不将历史 CI 结果视为本次验证结果。

## 四、发现汇总

### 4.1 P1 级

| 编号 | 位置 | 发现与影响 | Android 对照 | 处置状态 |
|---|---|---|---|---|
| F1 | `Xinghuo/Data/XinghuoWasherPayTokenProvider.swift:139-158`、`Xinghuo/Data/XinghuoRepositoryImpl.swift:53-72` | 星火信封 `code=401` 时调用 `repository.ensureSessionToken()` 期望自动重登，但该方法只要 `sessionHolder.session.token` 非空即直接返回旧 token，未清除失效 token、未触发 `login`；重试请求携带同一失效 token 再次 401。真实账号会话过期后自动重登不生效，洗衣机截取模式返回业务错误直至用户手动重新登录。现有用例使用契约假仓库（`reloginCalls`）且 URL 桩不校验 Authorization，未覆盖真实仓库组合。 | Android `XinghuoRepositoryImpl.ensureSessionToken` 同样“非空直接返回”，`XinghuoWasherPayTokenProvider.authorized` 同样调用该方法；两端同源缺陷。 | 已修复（见第七节） |
| F2 | `PenguinLife/Data/PenguinLifeWaterRepository.swift:79-106,108-115,206-215` | 饮水订单分页 `fetchOrderListPage` 仅解包传输结果，未调用 `envelope.requireSuccess()`；业务失败（如登录失效、风控拒绝等 `code≠0`）时 `extractPageItems` 返回空数组，分页以“短页”正常结束，`refreshWaterOrders` 将空列表写入快照并返回成功，卡片由“—”变为 0 次 / 0.00L / ￥0.00，且不触发失败清空逻辑。 | Android `PenguinLifeWaterRepository.kt:86-118,215-220` 同样未调用 `requireSuccess()`；同源缺陷。 | 已修复（见第七节） |
| F3 | `PenguinLife/PenguinLifeBalanceCardViewModel.swift:40-51,74-101`、`PenguinLife/PenguinLifeBalanceCardView.swift:14-38`、`PenguinLife/PenguinLifeWaterCardViewModel.swift:68-79,123-155`、`PenguinLife/PenguinLifeWaterCardView.swift:21-35` | 退出登录时仅重置 `uiState` 并保留 `isLoading`，未取消或失效在途余额/饮水刷新任务；在途请求完成后成功分支仍写入 `uiState.balance` / 仓库 `ordersSnapshot` 并刷新界面。此时 `isLoggedIn=false`，视图的 `showValueLoading` 为 false，但数值直接读取 `balance` / `stats`，可能向后一屏展示上一账号的余额、小票、积分与饮水统计，形成隐私与显示异常。退出后 `waterRepository.resetOrdersSnapshot()` 一次清空不能阻止随后完成的请求重新写回。 | Android 余额卡与饮水卡 ViewModel 采用同类“重置展示但保留 isLoading”的写法，存在同源竞态；本次未逐行读取 Android 视图判定展示差异。 | 已修复（见第七节） |
| F4 | `Shower/Data/ShowerAuthRepository.swift:182-199` | `refreshAndCommit` 对 `refreshToken` 的任何失败（包括断网、超时等可恢复传输错误）均执行 `clearSessionIfGeneration` 清空本地会话并发送“登录已失效，请重新登录”。一次瞬时网络失败会使用户被登出，需要重新走 OAuth 授权。该行为被现有用例 `testRefreshSession_failureClearsSessionAndEmitsExpiredMessage` 固化。按 OAuth 平台实践，仅服务端明确拒绝刷新令牌（如 `invalid_grant`）才应清会话。 | Android `ShowerAuthRepositoryImpl.kt:202-214` 同样在任意失败时清会话并提示，两端一致；属共同行为缺陷而非 iOS 移植偏差。 | 已修复（见第七节） |
| F5 | `Shower/Settings/ShowerSettingsSectionView.swift:139-144`、`UI/Components/FlashFormControls.swift:50-82` | 浴室账密组“密码”输入框在 iOS 使用普通 `FlashOutlinedField`/`TextField`，以明文显示 6 位密码，仅键盘为 `.numberPad`；Android 使用 `KeyboardType.NumberPassword`（`ShowerSettingsSection.kt:309-320`），输入内容以密码圆点遮蔽并采用数字密码键盘。iOS 与 Android 可见效果不一致，且明文暴露学号密码。 | Android 已遮蔽输入；iOS 不一致。 | 已修复（见第七节） |

### 4.2 P2 级

| 编号 | 位置 | 发现与影响 | Android 对照 | 处置状态 |
|---|---|---|---|---|
| F6 | `Core/Security/FlashSecretCipher.swift:46-70` | （1）`keychainKey()` 读—生成—写非原子，并发首次加密可能生成两把密钥，后者覆盖 Keychain 中的前者，导致先写入的密文无法解密（R1）。（2）`decrypt` 用 `try?` 包裹整个 `AES.GCM.open(..., using: try keychainKey())`，Keychain 暂时性读取错误被吞并转为 `invalidCiphertext`；上层 `hydrate` 把解密失败视为密文损坏并清空本地会话/凭据（星火、胖乖、浴室三处均有此路径），存在瞬时 Keychain 错误导致登录信息被误清的数据风险（推断：依赖设备锁定或 Keychain 临时失败场景）。 | iOS 内部实现问题；Android Keystore 无对应实现。 | 已修复（见第七节） |
| F7 | `PenguinLife/Remote/PenguinLifeApiClient.swift:119-131` | 仅捕获 `CancellationError`，未像 `XinghuoApiClient.swift:93-97`、`ShowerHTTPClient.swift:66-69` 一样捕获 `URLError.cancelled` 并转换为 `CancellationError`。按平台常见行为，任务取消时 `URLSession.data(for:)` 可能抛出 `URLError(.cancelled)`，当前会被包装为 `.network`。影响：饮水停水取消轮询时 `PenguinLifeDispenseController.pollUntilSettled` 可能将取消当作网络失败，弹出“网络异常，请稍后重试”并把相位提前置为 idle；饮水刷新、洗衣机测价取消路径也会将取消误记为传输失败。具体是否抛 `CancellationError` 取决于系统实现，需实机验证（推断）。 | Android OkHttp 取消抛 `CancellationException` 且在各 `runCatching` 中显式透传；iOS 当前与自身其余两个 HTTP 客户端不一致。 | 已修复（见第七节） |
| F8 | `PenguinLife/Scan/PenguinLifeScanCamera.swift:96-100` | `configureSession` 中 `try? device.lockForConfiguration()` 失败后仍执行 `device.focusMode = .continuousAutoFocus` 与 `device.unlockForConfiguration()`；按 AVFoundation 约束，未成功加锁即修改设备属性会抛出 Objective-C 异常导致进程崩溃。同时判断条件使用 `isFocusPointOfInterestSupported` 而非 `isFocusModeSupported(.continuousAutoFocus)`。 | Android CameraX 自动对焦实现无对应风险。 | 已修复（见第七节） |
| F9 | `PenguinLife/Remote/PenguinLifeJson.swift:12-50,58-72`、`PenguinLife/Washer/PenguinLifeWasherOrderList.swift:73-75,91-93` | `JSONValue.number` 以 `Double` 保存所有 JSON 数值，超过 2^53 的整数 ID 会丢失精度；`primitiveContent` 与订单列表字段转换对超过 2^53 的数值退化为 `String(Double)`（可能输出科学计数法或末位失真）。若服务端 `order/list` 的 `id`、`orderId`、`goodsId` 或促销字段以 19 位 JSON 数值下发，后续导航、详情查询、优惠重建会使用错误值。Android `JsonPrimitive.content` 保留原始数字文本。当前测试与已知样例未证明服务端存在超过 2^53 的数值字段，列为风险。 | Android 保留原始文本，理论上更安全；是否实际触发待接口抓包确认。 | 已修复（见第七节） |
| F10 | `PenguinLife/Data/PenguinLifeWaterRepository.swift:44,58-76` | `ordersSnapshot` 为普通可变属性：`refreshWaterOrders()` 非 `@MainActor`，在后台执行上下文写入；`PenguinLifeWaterCardViewModel.publishUiState()` 在主线程读取；`resetOrdersSnapshot()` 主线程写入；`clearCaches()` 在 actor 跳转后写入。缺少同步或 actor/MainActor 隔离，构成数据竞争（当前 Swift 5 语言模式下不一定编译告警）。 | iOS 并发实现问题；Android 使用 `StateFlow` 线程安全。 | 已修复（见第七节） |
| F11 | `PenguinLife/Washer/PenguinLifeWasherSessionCoordinator.swift:51-65,368-386,823-854,986-1007` | （1）`start()` 取消 `loadTask`/`priceTask` 并重置状态，但不检查 `paymentTask`；支付链在途（建单、拉起支付宝、轮询）期间离开并重新进入页面会重置为加载态并启动新加载，加载结果可能覆盖支付忙态或互相丢弃，虽然 `selectSku/toggleAttach/confirmAndPay` 受 `paymentTask == nil` 保护，界面状态仍会短暂错乱；同时旧 `loadTask` 在取消后未检查 `Task.isCancelled`，同一 `goodsId` 重载时旧结果仍可写回。（2）`retry()` 在开关切换后先 `ensureToken(session)` 得到 `aligned`，随后 `aligned.createdOrder == nil` 时调用 `pay(session: aligned)`；`pay` 内部优先取 `currentSelectingSession`（仍是旧 state 中的旧会话），再次执行 `ensureToken`，截取模式下可能重复领取一个池账号 token 并丢弃 `aligned`。（3）`ensurePayMethod` 捕获任意 `PricingFailure` 均在截取模式下作废 token 重领，包括 `priceMissing`、`noAlipay` 或渠道业务错误，造成无谓的账号消耗与延迟。以上均与 Android 同源实现一致或高度相似，属于共同逻辑缺陷。 | Android 协调器结构相同；本次对照 `PenguinLifeWasherSessionCoordinator.kt:474-492,931-948,1117-1139`。 | 已修复（见第七节） |
| F12 | `PenguinLife/Washer/PenguinLifeWasherStores.swift:30-34,122-135` | `PenguinLifeWasherRunningOrderStore.register` 注释声明“同订单号原位更新”，实现为先 `filter` 移除再追加，既有订单会移动到列表末尾；`entries` 的时间升序假设被破坏。当前使用方按 `goodsId` 建立字典，影响限于列表顺序与未来依赖顺序的消费方。`PenguinLifeWasherScannedStore.register` 则真正原位替换，两者语义不一致。 | 需对照 Android `PenguinLifeWasherRunningOrderStore` 是否同样追加；暂未确认。 | 已修复（见第七节） |
| F13 | `PenguinLife/Washer/PenguinLifeWasherCardViewModel.swift:291-343`、`PenguinLife/Washer/PenguinLifeWasherOrderList.swift:131-145` | 登记运行订单刷新：`fetchOrderDetail` 成功但 `detail.orderStatus` 缺失或非运行态时，`toWasherRunningOrder` 返回 nil，此分支 `order == nil && error == nil` 直接 `runningOrderStore.remove(orderId:)`。若服务端响应暂时缺少 `orderStatus`（弱 schema 允许解码为 nil），登记会被误判为终态移除，主页卡丢失运行中倒计时；对比扫码剔除路径（`pruneScannedDevices:262`）明确“状态未知不算终结，防误删”，两处策略不一致。 | Android 订单映射同样要求 `orderStatus == 2`；需确认 Android 卡片刷新是否区分“未知状态”。 | 已修复（见第七节） |
| F14 | `PenguinLife/Payment/PenguinLifeAlipayGateway.swift:16-36,71-91` | `pay` 使用 `CheckedContinuation` 单槽 `pending`，未使用 `withTaskCancellationHandler`：若支付任务被取消，continuation 永不恢复；若在上一笔未回调时再次调用 `pay`，`pending` 被覆盖，上一调用任务永久挂起。当前协调器用 `paymentTask` 保证同一时刻仅一次调用且从不取消支付任务，因此暂不可触发，列为风险。 | iOS 平台实现问题；Android 通过 Activity 结果回调，无对应 continuation 槽。 | 已修复（见第七节） |
| F15 | `Shower/Data/ShowerLiveDataSource.swift:736-770,421-452` | （1）`door.update` 消息经 `parseDoorUpdate` 解析，`payload.doors` 缺失或类型不符时返回空数组，`handleMessage` 未区分“字段缺失”与“空列表”，直接 `doors = parsed` 并递增版本，可能把正常喷头网格清空。（2）引导超时路径 `armBootstrapDeadline` 仅调用 `applyLiveRefreshOutcome(.failure)` 与 `clearHungSocketRef`，未发布 `isSocketConnected=false` 状态；恢复重连前 UI 可能短暂保持已连接标志（下一轮 `openSocket` 会发布连接中状态）。 | 需对照 Android WSS 解析与超时状态发布；iOS 侧解析缺失字段处理存在风险。 | 已修复（见第七节） |
| F16 | `Shower/Data/ShowerAuthRepository.swift:250-302`、`Xinghuo/Data/XinghuoRepositoryImpl.swift:53-72` | `completeAuthorization` 由回跳触发独立 `Task`，未校验当前是否仍存在同一待处理授权或是否已发起新一轮授权：旧授权码兑换较慢、用户重新登录成功后，旧任务完成会再次 `incrementGeneration` 并保存旧会话，覆盖新登录。同类风险：星火自动重登与用户在设置页登出并发时，重登完成会重新写回登录态（`XinghuoRepositoryImpl.ensureSessionToken` 无单飞与登出代次校验）；星火连续多次 `ensureSessionToken` 无单飞会并发登录。 | Android `ShowerAuthRepositoryImpl.completeAuthorization` 同样无进行中授权代次校验；星火仓库同样无单飞。 | 已修复（见第七节） |

### 4.3 风险观察项（R）

| 编号 | 位置 | 观察项 | 说明 |
|---|---|---|---|
| R1 | `Core/Security/FlashSecretCipher.swift:62-70` | Keychain 密钥首次生成非原子 | 见 F6；当前启动路径对同一 keyAlias 的首次加密均为串行调用，暂未发现并发首加密路径。建议后续改为串行队列/锁内二次检查。 |
| R2 | `Core/Network/NetworkWatcher.swift:35-52,88-128` | `pendingRestored` 只向首个补发订阅者回放一次 | 恢复事件发生时若已有订阅者则直接派发，不置 `pendingRestored`；无订阅者时仅首个后加入者获得一次回放。首次系统路径回报不触发任何回调（与类注释一致）。当前首页订阅在 `onAppear` 注册，其他刷新使用 `RefreshExecutor` 网络代次而非该回调，暂不影响既有功能。 |
| R3 | `Core/Network/RefreshExecutor.swift:43-73,129-156` | 取消后 task group 需等待不响应取消的块；成功但 epoch 变化会重跑 | 结构式并发 `withTaskGroup` 在 `cancelAll()` 后仍等待子任务结束；若网络请求底层不响应取消，放弃当前代次被延迟。`execute` 在结果成功且 `epochChanged` 时仍进入下一轮，可能重复刷新；与登录态等业务成功结果组合时仅多一次请求。 |
| R4 | `Home/HomeView.swift:84-91` | 下拉刷新未等待浴室刷新完成 | `refreshAllAwait` 调用 `showerCardViewModel.refresh()`（内部自行创建 `Task`）后未 `await`，下拉刷新指示在余额/饮水/洗衣机完成后即结束。Android `HomeScreen.kt:83-102` 的下拉刷新同样调用非挂起的 `refreshAll("pull")` 且 `isRefreshing=false`，两端行为一致；是否改为等待浴室刷新需产品确认。 |
| R5 | `Settings/PenguinLifeSettingsViewModel.swift:75-157` | 发送验证码、登录、Token 导入缺少重入保护 | 方法入口未检查 `isSendingCode/isLoggingIn/isImporting`；发送验证码期间按钮仍可用（`PenguinLifeSettingsSectionView.swift:172-190` 只判断手机号长度与冷却秒数），连续点击可并发发起多个请求并互相覆盖 loading 状态。登录/导入按钮虽由 `isLoggingIn/isImporting` 禁用，但状态在 `Task` 内才置位，存在极短窗口重复触发。 |
| R6 | `Settings/PenguinLifeSettingsViewModel.swift:170-200,244-256` | 退出登录未取消验证码冷却任务 | `confirmLogout` 重置 `uiState`，但 `cooldownTask` 仍在运行并继续写入 `sendCodeCooldownSeconds`；重新登录后在旧倒计时结束前发送按钮保持禁用。`confirmClearLocalSession` 同样未取消冷却。 |
| R7 | `Settings/PenguinLifeSettingsViewModel.swift:103-129`、`PenguinLifeSettingsSectionView.swift:145-164` | 验证码登录成功未清空验证码输入 | 成功后会话切换为已登录行，输入值仍保留在 `uiState.verifyInput`；若随后仅清除本地登录（`confirmClearLocalSession` 只保留 token 预填），旧验证码仍留在表单内。是否与 Android 行为一致待确认。 |
| R8 | `Settings/PenguinLifeSettingsSectionView.swift:139-150` | 手机号/验证码过滤使用 `Character.isNumber` | 该属性包含非 ASCII 数字（全角数字、阿拉伯—印度数字等），长度校验按字符数计为 11 后提交，服务端可能拒绝；Android 通常只接受 ASCII 数字输入。属边界输入差异。 |
| R9 | `PenguinLife/Washer/PenguinLifeWasherView.swift:95,187,225`、`PenguinLife/Washer/PenguinLifeWasherSessionCoordinator.swift:165-171` | 可选值比较与空串价格展示 | Swift 中 `selectedSku?.attach != 0` 在 `selectedSku == nil` 时为 true（与 `Optional(0)` 比较为不等），导致 SKU 列表为空但附加商品非空时仍展示附加商品区并允许勾选；`toggleAttach` 同样放行。SKU 行价格使用 `sku.discountPrice ?? sku.price`，若接口返回空串 `""` 会展示“¥”后无数字，而本地估算函数已对空串做回退。是否在真实接口出现空串待抓包确认。 |
| R10 | `PenguinLife/Data/PenguinLifeWaterSyncPollDecision.swift:41-52`、`PenguinLife/PenguinLifeDispenseController.swift:259-287` | `water/sync` 返回 `data:null` 时立即重试无延迟 | `continueImmediate` 分支不睡眠，`pollUntilSettled` 会紧密循环请求，服务端长时间返回 null 时形成高频轮询；注释表明这是对应 Android 的既有设计，列为性能风险。 |
| R11 | `Shower/Data/ShowerLiveStateStore.swift:15-40` | 持有 `NSLock` 期间同步向 Combine 订阅者发送值 | 当前 Card/Settings ViewModel 通过异步序列在主线程消费，未见订阅回调内重入；若未来新增同步 `sink` 并在回调内调用 Store 方法，非递归锁存在死锁风险。 |
| R12 | `Xinghuo/Remote/XinghuoDtos.swift:40-43`、`Xinghuo/Remote/XinghuoApiClient.swift:108-117` | 星火列表整体解码失败即空列表；HTTP 401 归为传输错误 | `XinghuoMachineListDto` 使用 `try? decode([XinghuoMachineItemDto]) ?? []`，单个条目字段异常会使整份清单变为空，继而触发自动绑定流程。`XinghuoApiClient` 对 HTTP 401 按非 2xx 抛出 `XinghuoError.network("HTTP 401")`，仅信封 `code=401` 会走重登判断，若服务端以 HTTP 状态码表达登录失效则不会触发重登。 |
| R13 | `Shower/Data/ShowerAuthRepository.swift:76-132,169-180`、`Shower/Data/ShowerConcurrency.swift:4-40` | 授权回调与异步互斥的取消语义 | `handleAuthorizationRedirect` 对同一次 `pendingAuthorization` 一次性消费，但未拒绝并发新授权下的旧回调完成；`ShowerAsyncMutex` 的等待 continuation 不感知取消，被取消任务仍会在拿到锁后执行临界区（例如刷新令牌请求仍会发出），随后再因代次校验放弃提交。 |
| R14 | `Shower/Data/ShowerJsonSupport.swift:24-42` | `int` 对 `Double(Int.max)` 上界判断可导致转换陷阱 | `Double(Int.max)` 实际等于 2^63，guard 允许 `double == 2^63` 通过后执行 `Int(double)` 会触发运行时陷阱。仅当外部 JSON 出现极大整数时触发，属健壮性风险。 |

## 五、逐模块记录

### 5.1 Core

| 文件 | 审查要点 | 结论与发现 |
|---|---|---|
| `Core/Logging/FlashLogger.swift` | `FlashLogSink` 单例、串行队列追加日志、100 MB 轮转、30 天与 1 GB 清理、ISO-8601 毫秒时间戳、ECS 字段与任务本地 trace 注入、错误堆栈 | 通过（日志侧观察项）：写入经串行队列；`timestamp()` 每次新建 `DateFormatter` 为性能观察项，不影响功能；`pruneArchives` 以 `hasPrefix("flash.")` 过滤会把当前活动文件 `flash.log` 也纳入归档列表（排序在归档文件之后，当前总量与容量路径下不会被优先删除）；同一秒内连续两次轮转目标文件名相同，`moveItem` 失败后旧大文件继续追加，极端情况下突破单文件上限（属日志健壮性问题，不影响业务）。日志失败不阻塞业务。 |
| `Core/Logging/OperationTrace.swift` | traceId 生成（32 位 hex）、`TaskLocal` 传递、共享 trace 嵌套、`success/outcome/failure/subEvent/event` 收口、取消与异常日志 | 通过（观察项）：`run` 复用已有 recorder 时，开始日志临时切换 action 后恢复，而块内日志沿用外层 action；嵌套操作在已有 outcome 后失败不会覆盖既有 outcome，仅影响日志归因，不影响业务返回值。`withTemporary`/`withStandalone` 在闭包内同步修改共享 recorder，跨并发子任务时日志字段可能交错（已记录）。`event` 使用独立 trace，取消以 `unknown` 收口且保留 `CancellationError` 抛出。 |
| `Core/Network/NetworkWatcher.swift` | `NWPathMonitor` 首次路径回报、接口名与可用性变化、epoch 递增与主线程发布、恢复回调/默认网络变更回调、等待 epoch 变化 | 通过（观察项 R2）：首次回报只记录状态不通知；`previousInterface` 与 `satisfied` 任一变化递增 epoch；恢复回调在 `DispatchQueue.main.async` 派发；`waitForEpochChange` 50 ms 轮询、取消即退出。`pendingRestored` 仅首个后加入订阅者回放一次。 |
| `Core/Network/RefreshExecutor.swift` | actor 单飞合并、按 epoch 记录、成功/失败/取消、瞬态失败判定（URLError、PenguinLifeError.network）、3 次重试间隔 1 s/3 s、总量上限 6 次、代次切换重跑 | 通过（观察项 R3）：合并并发调用并等待同一结果；`isTransient` 将任意 URLError 视为可重试（含 `.cancelled`，若业务块返回该错误会被重试）；`withTaskGroup` 在取消后仍等待不响应取消的 block；成功但 epoch 变化仍重跑一轮。当前调用方结果返回正确，仅产生额外等待/请求。 |
| `Core/Security/FlashSecretCipher.swift` | `kc1:` 前缀、AES-256-GCM（12 字节 nonce + 密文 + 16 字节标签）、Keychain 读写、`kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly`、错误类型 | 发现 F6 与 R1：并发首次生成密钥存在竞态；`decrypt` 中 `try?` 吞掉 Keychain 错误并归类为密文无效，可能触发上层清空本地凭据；Keychain 每次加解密实时读取，未做内存缓存（性能观察项）。正常密文加解密格式与认证标签校验正确。 |
| `Core/Storage/FlashPreferences.swift` | `UserDefaults` 字符串/布尔读写与 nil 删除 | 通过。写入为同步内存更新，不含阻塞 I/O；字符串 nil 删除键；无业务校验逻辑。 |

### 5.2 App

| 文件 | 审查要点 | 结论与发现 |
|---|---|---|
| `App/AppContainer.swift` | 单例装配顺序、三类本地数据水合、远端/仓库/ViewModel/协调器依赖注入、Keychain 别名、前后台观察器启动 | 通过。初始化顺序为：偏好/加密→胖乖本地会话水合→远端与仓库→设置偏好/洗衣机本地存储→星火本地水合→星火远端/仓库/设置 VM→洗衣机协调器与卡 VM→余额/饮水仓库与 VM→出水控制器→浴室本地水合/认证仓库/远端/实时数据源/仓库/消息总线/刷新与命令协调器/卡 VM/设置 VM→前后台观察器。水合均为同步完成后再建上层对象，未发现未水合先读取路径。浴室 Keychain 别名 `remote_shower_credentials` 与 Android 别名是否需一致属内部实现，已按 iOS 平台实现。 |
| `App/FlashApp.swift` | 未捕获异常日志、启动日志、`@UIApplicationDelegateAdaptor`、根视图与 Toast 浮层、URL Scheme 回调（`flash` 支付宝、`com.ryanliu.flash` 浴室 OAuth）、`scenePhase` 前后台转发 | 通过。启动回调先初始化容器并记录版本日志；`onOpenURL` 将 scheme 小写后分别路由到支付宝网关与 `ShowerAuthRepository.handleAuthorizationRedirect`（主线程调用）；`scenePhase` 仅在 `active/background` 转发浴室观察器，`inactive` 不触发断开或重连，符合后台策略。 |
| `App/FlashRouter.swift` | 路由枚举 `settings/scan/washer`、栈式导航、扫码登出栈并压入洗衣机页、扫码饮水机回首页、导航日志 | 通过。`openWasherFromScan` 先弹出扫码页再追加洗衣机路由，日志顺序对应；`navigateHomeFromScan` 仅弹栈；设置页每次进入新建胖乖设置 ViewModel，星火/浴室设置 VM 为容器共享实例，状态生命周期符合设计。 |

### 5.3 Home / Settings

| 文件 | 审查要点 | 结论与发现 |
|---|---|---|
| `Home/HomeView.swift` | 五卡装配、`onAppear` 注册网络恢复并刷新、`scenePhase` 后台返回刷新、网络恢复订阅生命周期、下拉刷新等待、洗衣机卡倒计时与点击动作、`FlashTopBar` 设置入口 | 通过（观察项 R4）。`onDisappear` 移除恢复回调，重新出现重新注册；`wasBackground` 仅在进入后台后回前台触发刷新；网络恢复回调弱引用四个 VM 并在主线程刷新。`refreshAllAwait` 未等待浴室刷新（`refresh()` 无返回值且内部起 Task）。洗衣机卡 `entries[goodsId] ?? nil` 正确扁平化双层可选；加载中禁用卡片点击；`TimelineView` 每秒刷新剩余时间与故障/空闲态优先级由纯函数决定。 |
| `Settings/SettingsView.swift` | 设置页壳层、三分区顺序（胖乖生活、星火助手、浴室状态）、胖乖设置 VM `StateObject` 生命周期、滚动键盘收起与日志 | 通过。壳层无业务逻辑；`scrollDismissesKeyboard(.interactively)` 与导航栏隐藏符合统一页面样式；胖乖设置 VM 每次入栈创建，星火/浴室 VM 复用容器实例。 |
| `Settings/PenguinLifeSettingsViewModel.swift` | 验证码发送与 60 秒冷却、短信登录、Token 导入、退出确认/服务端注销/清除本地、仅清本地并预填 Token、积分抵扣开关、异步错误文案与主线程状态更新 | 发现 R5/R6/R7 与 F3 关联（退出登录未取消在途余额/饮水刷新；见对应 VM）。`confirmLogout` 对服务端注销失败仍清本地并拼接“，已清除本地登录信息”提示，符合仓库“先注销后清本地、本地清除优先”的语义；`clearCaches` 逐出饮水详情缓存与快照。`setUsePointsDiscount` 的异常提示分支在现有实现中不可触发（偏好写入不抛错），仅作冗余观察。 |
| `Settings/PenguinLifeSettingsSectionView.swift` | 登录方式分段选择（验证码/Token）、手机号与验证码 ASCII 过滤与长度限制、发送验证码冷却宽度锚定与禁用、登录/导入按钮可用态、Token 复制、退出登录底部弹层三按钮、积分开关、账号区与 Token 展示 | 发现 F5 的通用输入框基础（明文 `TextField`，浴室密码框复用同组件）；本文件自身发现 R8（`Character.isNumber` 接受 Unicode 数字）。`sendCodeAction` 未根据 `isSendingCode` 禁用（R5）；Token 复制前检查 `trimmedNonBlank`；退出弹层文案包含两种清除策略的差异说明，按钮依次回调并关闭；`selectedMethod` 为视图本地状态，切换后不清空输入，符合表单预期。 |

### 5.4 UI

| 文件 | 审查要点 | 结论与发现 |
|---|---|---|
| `UI/FlashToastCenter.swift` | 单例、主线程隔离、空白丢弃、2.5 秒自动消退、新消息取消旧定时器 | 通过。`Toast.id` 每次新建保证相同文案重新触发 `.id` 过渡；空白消息不展示；任务随中心对象存活，旧任务取消后不会误清后续消息。 |
| `UI/Theme/FlashTheme.swift` | 间距/尺寸/圆角令牌、字号体系、动态浅深色色值、`String.trimmedNonBlank` | 通过。动态色基于 `UIColor` trait 回调；颜色表为 Zinc 中性色加 Error 彩色，与 Android 主题令牌语义一致；`trimmedNonBlank` 去除首尾空白与换行后空串返回 nil。 |
| `UI/Components/FlashComponents.swift` | 统一卡片阴影/描边、指标列（点击包装、加载扫光、无值“—”）、扫光条动画、顶栏（可选返回与尾部视图、无障碍“返回”）、Toast 浮层日志与动画 | 通过。`FlashMetricColumn` 点击时整列按钮化；`value ?? "—"` 在 nil 时占位，空串会显示空白（调用方保证不传空串）；Toast 浮层 `allowsHitTesting(false)` 不拦截触摸，文案变化记录 `user-message` 事件。 |
| `UI/Components/FlashFormControls.swift` | 实心主按钮禁用对比度、描边按钮、带标题输入框（可选尾部控件、键盘类型、禁用自动大写与纠错） | 通过（能力观察项）：仅提供普通 `TextField`，无密码输入模式；浴室密码明文展示问题见 F5。输入框未实现粘贴/清除通用能力，由调用方通过尾部闭包提供。 |
| `UI/Components/FlashQuickCell.swift` | 设备格按钮化、禁用态、扫光底裁剪圆角、无障碍标签、无限扫光动画 | 通过。禁用时 `.disabled(!enabled)` 同时禁止点击与无障碍激活；扫光层 `allowsHitTesting(false)`；`onAppear` 重置相位并启动循环动画。 |

### 5.5 PenguinLife

#### 5.5.1 Remote

| 文件 | 审查要点 | 结论与发现 |
|---|---|---|
| `PenguinLife/Remote/PenguinLifeApiConfig.swift` | 网关地址、官方 App 版本/渠道/UA/签名密钥、头部名、全部接口路径、字段名、displayTag/品类码常量 | 通过。常量为集中配置，路径与 Android 接口名一致；`Version`/UA 保持 1.143.1 与 `android_app` 渠道（服务端协议要求）；`channelRelease=wechat` 仅用于 `user/release` body；`orderStatusAll=""`、`displayTagWater="003"`、饮水品类 `04`、洗衣机 `00` 与调用方一致。 |
| `PenguinLife/Remote/PenguinLifeSignCalculator.swift` | `sign` 明文拼接与 SHA-256 小写、路径补前导 `/`、空 token 仍签名、`orderRiskSign` 风控专用拼接与参数顺序 | 通过。明文顺序与文档一致：`appSecret&channel&timestamp&token&version&/<path>`；风控版增加 `categoryCode&imei&lat&lng` 并保持字母序；测试覆盖已知向量与字段变化。 |
| `PenguinLife/Remote/PenguinLifeApiClient.swift` | 全表单 POST、Header 注入（版本/渠道/时间戳/签名/UA/Content-Type/phoneBrand/Authorization）、tokenOverride 与 orderRisk 头、表单编码、HTTP 状态与信封解码、取消与错误映射 | 发现 F7：取消仅识别 `CancellationError`，未转换 `URLError.cancelled`，可能被记为网络错误；其余逻辑：无 token 省略 Authorization；风控头在存在 risk 时注入五个头；非 2xx 与解码失败均映射 `PenguinLifeError.network`；`formEncode` 按字典序编码字段。 |
| `PenguinLife/Remote/FlexibleDecoding.swift` | `flashRequiredInt64/Int/String` 抛错、`flashString/Int/Int64/Bool/Double/IntArray` 宽松解码（数字/字符串/布尔互转） | 通过。`flashInt64` 支持 JSON 整数与数字字符串，不经过 Double；`flashInt` 支持 Int/String/Double 截断；`flashBool` 识别 `"true"/"1"`、`"false"/"0"` 与整数；`flashIntArray` 对字符串数组缺失项填 0。宽松策略与弱 schema 兼容目标一致。 |
| `PenguinLife/Remote/PenguinLifeDtos.swift` | 洗衣机附加商品/预览项/预览/子单/创建/组合详情/订单详情/支付渠道/预支付/支付结果/设备健康/扫码/商品详情/SKU/店铺轮廓 DTO 字段与缺失默认值；`combineNo` 仅在 `tradeType==2` 且 `tradeNo` 非空时生成 | 通过（边界观察）：预览与子单等字段缺失按默认值；`combineNo` 处理了空串；`PenguinLifeGoodsDetailDto` 必填 `goodsId`；`tradeNo` 缺失默认空串会把后续错误推迟到接口层；整体与领域映射一致。精度相关风险见 F9（预览 `promotions` 经 `JSONValue` 重编码可能丢失大整数原始文本）。 |
| `PenguinLife/Remote/PenguinLifeDispenseDtos.swift` | 饮水 unlock/msgSync/waterSync/afterPayCreating/orderSync DTO 宽松解码；`requireOptionalData` 语义 | 通过。可选载荷在 data 缺失或 null 时返回 nil，解析失败转网络错误；msgSync 的 `code` 用字符串宽松解码，兼容数字编码；afterPayCreating 缺失字段回落空串/0。 |
| `PenguinLife/Remote/PenguinLifeJson.swift` | `JSONValue` 编解码、数字/布尔/字符串优先级、`primitiveContent`、`boolValue`、`PenguinLifeJson.decode` | 发现 F9：数值统一存为 Double，精度与原始文本在超过 2^53 时丢失；`primitiveContent` 对整数值在范围内转 Int64 字符串，否则 `String(Double)`；布尔解析先于数字（避免 JSON true 被当数字）；`decode(from: JSONValue)` 通过重新编码再解码，同样受精度影响。 |
| `PenguinLife/Remote/PenguinLifeError.swift` | 错误分类（notLoggedIn=code 2、invalidSmsCode=1001、business、network）、`isNetworkFailure`、信封 `requireSuccess/requireData/requireOptionalData/decodeBooleanData`、`toPenguinLifeError` 兜底 | 通过。`requireData` 先校验 code 再校验 data 非 null，缺 data 抛 `business(code:0,msg:"")`（上层通常回落步骤文案）；`decodeBooleanData` 支持 true/false 与字符串；`toPenguinLifeError` 将未知错误统一归 `.network`，保证 `penguinLifeUserMessage` 不泄露技术串。 |
| `PenguinLife/Remote/PenguinLifeRemoteDataSource.swift` | 全部网关端点封装、body token 自动注入（不覆盖显式 token、支持 tokenOverride）、取消透传、风险上下文组装 | 通过。仅 `userInfo` 等显式传 token 字段时保留调用方值；其他接口自动附加当前会话 token 或覆盖 token；`goodsWaterUnlock` 附加 `PenguinLifeOrderRisk`（默认品类 04）；`tradeCreate` 同时携带 tokenOverride 与风控；传输结果统一 `Result`，`CancellationError` 原样返回。 |

#### 5.5.2 Core / Session

| 文件 | 审查要点 | 结论与发现 |
|---|---|---|
| `PenguinLife/Core/PenguinLifeSession.swift` | 会话模型（token/phone/isLoggedIn）、`PenguinLifeSessionHolder` 锁保护、观察者注册/移除、水合门控 3 秒等待与超时日志 | 通过。`set` 在锁外复制观察者后回调，避免观察者内部再读 holder 死锁；注释明确回调在调用线程触发，各 VM 自行切主线程；`authorizationToken` 取消时提前结束等待并返回当前内存 token。观察者字典未提供弱引用，由订阅方持有 id 决定生命周期，当前 VM 持有 id 不注销（随单例存活，影响有限）。 |
| `PenguinLife/Core/WasherPayTokenProvider.swift` | 截取开关协议、`prepareTokenSource` 入参与错误文案约定、`WasherPayTokenSource.acquireToken` 契约 | 通过。协议语义清晰；注释约定失败错误为可展示文案；无实现逻辑。 |
| `PenguinLife/Session/PenguinLifeLocalSessionStore.swift` | token/phone 分键加密存储、空串不加密、水合解密与损坏清空、`markHydrated` | 通过（观察项）：`saveSession` 先写 token 再写 phone，若 phone 加密抛错会留下新旧不一致（Keychain 错误场景，低概率）；`decodeField` 将缺失键与空串均视为空串，损坏才返回 nil；水合后置位。 |
| `PenguinLife/Session/PenguinLifeSessionRepository.swift` | 发送验证码、短信注册登录（code=0 但无 token 的业务错误）、服务端注销 + 本地清除顺序、仅清本地、Token 导入经 `user/info` 校验并保存 phone | 通过。`logout` 先请求 `user/release`（body channel=wechat），无论结果先清本地再抛出服务端失败，符合“本地清除优先”；`login` 缺 token 时给出明确业务文案；`importSession` 未对传入 token 去空白（调用方 ViewModel 已 trim）；`decodeScalar` 数字转字符串存在大数精度风险（token/phone 实际为字符串）。 |

#### 5.5.3 Data

| 文件 | 审查要点 | 结论与发现 |
|---|---|---|
| `PenguinLife/Data/PenguinLifeDevicePreferences.swift` | 积分抵扣开关读写与日志 | 通过。缺省 false；写入 UserDefaults 布尔并记录事件。 |
| `PenguinLife/Data/PenguinLifeUserMessage.swift` | 业务错误透传服务端 msg、空白回落网络文案、传输/解析统一网络文案、未知错误归类 | 通过。`penguinLifeBusinessMessageOrNull` 对 code 2/1001/business 返回 trim 后非空原文，空白返回 nil；`toPenguinLifeError` 将非 PenguinLifeError 归 network。 |
| `PenguinLife/Data/PenguinLifeDeviceErrorCodeLabels.swift` | 设备错误码到语义分类与长短文案的映射、未知码“异常”、优先服务端 `deviceErrorMsg` | 通过。码表覆盖 0/空、2/4109、7、-100、4000、4111/4112、4204、4107、4103/4110/4201/4202 与 default；长短文案与 Android 对照一致；`penguinLifeDeviceGoodsUserMessage` 先取服务端去空白原文。 |
| `PenguinLife/Data/PenguinLifeModels.swift` | 扫码结果 `isWaterDispenser`、店铺轮廓、洗衣机品类常量、`PenguinLifeWasherStatusEntry` 构造与清洗（imei/categoryCode trim） | 通过。`ScanV2Result.isWaterDispenser` 严格比较 `04`（未 trim，服务端标准值）；状态条目把空白 imei/categoryCode 归一为 nil；`toWasherStatusEntry` 使用设备错误码统一标签。 |
| `PenguinLife/Data/PenguinLifeBalance.swift` | 余额快照字段、分转元格式化（零填充、负数处理）、`user/balance` 获取与空 data 报错 | 通过（边界观察）：`formatTokenCoinFen` 正确处理负数与两位小数；`abs(Int64.min)` 极端输入会溢出，实际数值远小于该范围；`tokenCoin/integral` 经 `primitiveContent` 转 Int64（大数精度风险同 F9）。 |
| `PenguinLife/Data/PenguinLifeWaterStats.swift` | 日/昨日/近 7 天窗口边界（本地时区、6 天跨度）、订单解析时间、水量/金额格式化、窗口聚合独立判定、筛选循环反向顺序与未知偏好回落 | 通过。`last7DaysStart = today - 6 天` 形成含今日 7 个自然日窗口；`formatWaterVolumeLiter` 两位小数 + L、金额两位小数 + ￥（Decimal 转 Double 格式化，金额范围安全）；`nextWaterFilterGoodsId` 未知值按“全部”后进入最后设备；测试覆盖边界与聚合。 |
| `PenguinLife/Data/PenguinLifeWaterDetailCache.swift` | actor 串行、LRU 容量 64、磁盘 JSON 持久化与恢复、单条损坏跳过、清空与 `ensureLoaded` 幂等 | 通过（观察项）：`put` 每次写穿全量缓存，编码开销为性能观察项；恢复按字典遍历顺序重建 `recency`，重启后淘汰顺序非确定但不影响命中正确性；`JSONValue` 重编码精度风险同 F9。 |
| `PenguinLife/Data/PenguinLifeWaterRepository.swift` | 分页 30 条/最多 10 页、短页/最早时间越界停止、去重 ID、详情 LRU 缓存 + 重试 1 次、无效订单剔除、窗口过滤、金额=payPrice+tokenCoinDiscount（去掉￥前缀）、快照更新与清空 | 发现 F2（分页未校验信封业务码）、F10（`ordersSnapshot` 跨线程无同步）。其余：取消透传；详情失败最终使整次刷新失败且不写部分快照；分页无法覆盖 7 天超过 10 页抛专用错误；`itemNavigationId` 支持 id/orderId/orderNo；`itemGoodsId` 取首个 `tradeOrderItem.goodsId`。 |
| `PenguinLife/Data/PenguinLifeWaterFilterStore.swift` | 设备筛选偏好读写（空白视为全部）、nil 清除 | 通过。`setFilterGoodsId` 标为 async 但内部同步写偏好；写入主线程调用；`filterGoodsId` 空白返回 nil；无异常路径。 |
| `PenguinLife/Data/PenguinLifeWaterSyncRepository.swift` | preSyncWater 必填 data、unlock 表单+风控头+缺 msgId/orderNo 网络错误、msgSync/waterSync 可选 data、endWater 只校验成功码、afterPay creating/orderSync、`awaitMsgSyncAck` 15 秒轮询（1 秒间隔、取消返回 false） | 通过。所有方法统一 `requireSuccess`；`unlock` 缺少 data 转网络错误以阻止无 msgId 继续；`waterSync` data null 返回 nil 供立即重试；`awaitMsgSyncAck` 识别 `state=ok`（忽略大小写）或 `code=05`，取消返回 false（调用方表现见 F7/R 说明）。 |
| `PenguinLife/Data/PenguinLifeWaterSyncPollDecision.swift` | unlock promotions JSON（-6/-7/±8）、msg 成功判据、结算判据（状态 3/5 + amount>0 + identify 非空）、poll 决策映射（null 立即、status6 故障、结算、使用结束、延时） | 通过（性能观察 R10）。金额使用 `Double(amount)` 判断正数；`identify` trim 后作为结算订单号；状态 3/5 无用量的“使用结束”分支；null 无延迟紧循环（对应 Android 既有逻辑）。 |
| `PenguinLife/Data/PenguinLifeDeviceGoodsRoute.swift` | 设备可用码（空/0）、软占用码（2/4109）、硬不可用拦截文案、软占用仅 Fresh 拦截、饮水机判定 | 通过。`goodsRoute` 将可用与软占用均视为可进入，软占用由 `water/sync workStatus` 或 Fresh 预检再区分；`softInUseMessage` 仅在软占用时返回服务端/码表文案；`isWaterDispenser` 严格比较未 trim 的品类码。 |
| `PenguinLife/Data/PenguinLifeDispenseAdmission.swift` | 准入事实结构、Resume/Busy/Fresh 分支（workStatus 2/3）、后付身份校验（payment=after、orgId/imei/shopId）、店铺轮廓回退零坐标、Fresh 软占用拦截、完整准入顺序与异常类型 | 通过（观察项）：店铺轮廓失败或缺失回退 (0,0) 且捕获所有错误（包括取消，会把取消降级为回退坐标后继续后续请求；入口开始阶段无取消入口，影响有限）；准入拦截使用 `PenguinLifeAdmissionBlockedError` 透传文案；身份缺失文案齐全；`resolveOutlineCoordinates` 日志记录失败。 |
| `PenguinLife/Data/PenguinLifeWaterAfterPay.swift` | 后付静默预检（渠道→积分风控→添加渠道→定位检查不拦截）、积分检查失败提示、creating 重试 10 次/1.5 秒、order/sync 轮询 10 次/1 秒、结算成功/失败 Toast、取消透传 | 通过（观察项）：`resolveUsePointsInPromotions` 捕获全部错误（含 CancellationError）返回 false 并提示“积分检查失败”，随后预检继续尝试添加渠道；若任务取消通常后续请求立即取消返回，不会误弹 fatal；但严格取消语义应单独透传 CancellationError。结算失败统一“结算失败”，成功统一“结算成功”。 |
| `PenguinLife/Data/PenguinLifeDevices.swift` | 预设饮水机 1100953315/1100953318/1100953319 与名称；筛选清单排除 1100953315 | 通过。与 Android 预设一致；筛选循环仍包含被排除设备的订单在“全部”统计中，独立筛选不可选左机。 |
| `PenguinLife/Data/PenguinLifeDeviceRepository.swift` | 扫码 v2、设备详情、洗衣机 SKU/附加商品、饮水 SKU（feature 含“饮水”优先）、店铺轮廓、风控、定位检查、后付渠道/添加渠道 | 通过（观察项）：SKU 空列表抛 `business(4111,"设备停用")`；`fetchWasherAttachItems` 在成功信封 data 缺失/null 时抛 `business(code:0,msg:"")`，上层用步骤文案回落（Android `requireData` 同样抛错）；`fetchAfterPayChannels` 按契约只校验信封成功码；`isCheckLocation` 未携带 categoryCode 头（Android 同名接口是否一致需确认，当前服务端契约按字段 body 判定）。 |
| `PenguinLife/Data/PenguinLifeDispenseSnapshots.swift` | 详情/SKU/unlock/msgSync/waterSync/afterPayCreating/orderSync 领域映射；详情 `extAttr.flowmeter` 与 SKU `extAttr.level[0].price` 解析；饮水 SKU 选型；unlock 缺 msgId/orderNo 抛网络错误 | 通过。`selectWaterSkuItem` feature 包含“饮水”优先否则首项；`parseGoodsDetailFlowmeter`/`parseSkuBillingRate` JSON 解析失败记日志返回 nil；`toGoodsDetailSnapshot` 将 orgId 转字符串；`WaterUnlockDto` 双重校验 msgId/orderNo 非空（repository 与 mapping 均校验）。 |

#### 5.5.4 Payment

| 文件 | 审查要点 | 结论与发现 |
|---|---|---|
| `PenguinLife/Payment/PenguinLifeWasherPaymentGateway.swift` | 支付网关协议、`PenguinLifeWasherPaymentResult` 语义（success/cancelled/failed(message)） | 通过。取消必须保留订单继续支付由协调器实现；协议便于测试替换；无逻辑缺陷。 |
| `PenguinLife/Payment/PenguinLifeAlipayGateway.swift` | 官方 SDK 调起支付宝（`fromScheme=flash`）、URL 回跳 `handleOpenURL`、结果字典解析 9000/6001/其它 memo、日志、单槽 continuation | 发现 F14（continuation 无取消处理、重复调用覆盖）。其余：orderInfo 空白直接失败“支付参数为空”；SDK 不存在或回调空字典走 failed(nil)；`handleOpenURL` 返回 true 仅表示已交给 SDK 处理；结果解析与日志状态映射正确。 |

#### 5.5.5 Scan

| 文件 | 审查要点 | 结论与发现 |
|---|---|---|
| `PenguinLife/Scan/PenguinLifeScanQrParser.swift` | 域名白名单（`qiekj.com` 或子域）、不校验 path、query 优先级 NQT→IMEI→SN、空白 trim 与跳过空值 | 通过。大小写规范化 host，拒绝后缀伪装 `evilqiekj.com`；校验 URLComponents 可解析；同键多个参数时选择首个非空值；测试覆盖根域/子域/伪装域/优先级/空值。 |
| `PenguinLife/Scan/PenguinLifeScanCamera.swift` | AVFoundation 会话生命周期（队列配置/启动/停止/手电）、元数据输出 QR 识别、预览层添加/尺寸更新、焦点配置、权限无关 | 发现 F8（锁失败仍修改 focusMode 的异常风险）；其余：会话在专用串行队列配置，离开页面 detach 停止运行并关手电；预览层主线程添加并清理旧层；相机输出回调主线程；`streaming/torchOn/hasFlashUnit` 发布状态在主线程更新；`CameraHostView.layoutSubviews` 同步子层 frame。`dismantleUIView` 不额外停止，依赖页面 `onDisappear`。 |
| `PenguinLife/Scan/PenguinLifeScanViewModel.swift` | 扫码解析→去重（2 秒窗口、已导航码值、识别在途单槽）→scan/v2 识别→洗衣机/饮水机/不支持分支、饮水机登记并开阀、2.5 秒提示自动消退、取消透传 | 通过。同码成功导航后永久忽略直至不同码；同码失败 2 秒后可重试；不支持设备提示；饮水机预设设备直接开阀，非预设先登记到控制器首格；排水机解析结果带预设名称或品类名回退“洗衣机/饮水机”；`resolveInFlight` 在 Task 结束复位；`onScannedConsumed` 先复位 pending 再导航防重放。 |
| `PenguinLife/Scan/PenguinLifeScanView.swift` | 权限模型首帧同步查询、首次自动请求、拒绝后引导设置、返回前台刷新权限、权限按钮文案、相机预览/手电按钮/取景提示层级、事件日志 | 通过。`init` 读取当前权限避免首帧闪烁；`onAppear` 非确定状态自动请求一次；按钮在无权限时整块可点，已拒绝打开系统设置，未决定请求权限；`didBecomeActive` 刷新权限；`pendingOutcome` 消费后复位并执行导航；`overlayMessage` 优先实时提示再默认引导语。 |

#### 5.5.6 Washer

| 文件 | 审查要点 | 结论与发现 |
|---|---|---|
| `PenguinLife/Washer/PenguinLifeWasherModels.swift` | 设备/SKU/附加商品/预览/创建单/组合单/订单快照/渠道/预支付/健康模型；DTO 到领域映射（组合单按 `goodsCategory=00` 找洗衣机子单；`completeTime`/`skuName`/`markMinutes`/`realPrice` 抽取；`oldOrder.orderStatus` 优先；`skuInfo` 内联或字符串解析 markMinutes） | 通过（观察项）：`OrderSnapshot.orderNo` 缺失回退 `id`/空串；`orderId` 缺失回退 `orderNo`；`markMinutesFromSkuInfo` 兼容对象与 JSON 字符串，解析失败日志；`combineDetail` 子单过滤按 `orderNo` 比较，若两单 orderNo 相同可能误判，实际唯一。 |
| `PenguinLife/Washer/PenguinLifeWasherSession.swift` | 会话字段与派生 `payPrice`/`estimatedPrice`/`paymentOrderNo`/`startOrderNo`/`detailOrderId`、状态枚举 12 态、全部用户文案、支付方式 payType（支付宝 13/余额 2）、渠道可用判断、0 元优先余额否则支付宝策略、本地估算（SKU 优惠价优先原价，附加项累加，两位小数四舍五入） | 通过（边界观察）：`payPrice` 取 `realPrice ?? discountPrice`，未把空串当缺失；`paymentOrderNo` 取 `combineNo ?? tradeNo`，`combineNo` 已在 DTO 过滤空白；`detailOrderId` 优先组合单洗衣机子单 id；本地估算空字符串价格会返回 nil；`Decimal(string:)` 未显式 POSIX locale，默认小数点格式在当前区域可用。 |
| `PenguinLife/Washer/PenguinLifeWasherTime.swift` | `yyyy-MM-dd HH:mm:ss`（本地时区、POSIX locale）解析毫秒时间戳；倒计时 `mm:ss` 最小 0；当前 epoch 毫秒 | 通过。解析失败返回空/记录日志；倒计时向上取整到秒级截断（直接整除、`max(0)`）；`String(format:"%02lld:%02lld")` 格式正确。 |
| `PenguinLife/Washer/PenguinLifeWasherOrderJson.swift` | 下单 items JSON（主 SKU + 附加商品 amount=copies、price 空串、soldType=1）、forbiddenPromotions（type 4、oldPromotionId 3482、orgId）、重选 promotions 映射（已用项 + 可用积分项 type 8）、创建单 promotions 追加排除项、auto 预估净价（realPrice - 积分 discountPrice）、JSON 排序键编码 | 通过（风险 F9 关联）：促销选项 `promotionId/assetId/orgId` 使用 `flashInt64` 精确解析，但原始 `promotions` 来自 `JSONValue` 重编码（F9）；`discountPrice` 使用 Double 参与减法（金额小，精度可接受）；`washersProvisionalNetPrice` 取首个可用积分项；`parseWasherPromotionOptions` 解析失败按空选项并记录日志。 |
| `PenguinLife/Washer/PenguinLifeWasherOrderList.swift` | `order/list` 弱 schema 项：标量转字符串（数字/布尔/null 区分）、`tradeOrderItem` 白名单抽取、导航 id（id→orderId→orderNo 首个非空）、goodsId 候选、运行单映射（status==2、goodsId 匹配）、快照映射、详情补齐完成时间、故障文案补齐 | 发现 F9（大数转字符串失真）与 F13（详情状态缺失时返回 nil 被判定终态）。其余：`field` 区分 null 与缺键；`withServerCompleteTime` 仅成功解析 completeTime 时覆盖；`withFaultText` 保留其它字段；排序/去重逻辑简单明确。 |
| `PenguinLife/Washer/PenguinLifeWasherOrderRepository.swift` | 预览 v4（items/promotions/isAutoSelectPromotion/forbiddenPromotions/payToken）、创建单（风控头 category 00、imei/lat/lng）、渠道查询（prePay/againPay、combineOrderStatus）、余额支付（orderId==-1 判失败）、预支付（prepayParam 非空校验）、支付状态、设备启动查询、详情、组合详情、故障查询、按状态订单列表（status 500、displayTag 001、page1 pagesize30） | 通过（观察项）：`preview` 内部把 items/promotions 字符串作为表单字段，字段名与 API 配置一致；`payWithBalance` 返回 data 中 orderId 为 "-1" 抛“余额支付失败”，其余缺失 data 走 requireData 业务空白错误（上层回落文案）；`fetchFaultSolution` 捕获全部错误返回 nil（故障查询失败不阻塞倒计时展示）；`fetchWasherStatusOrders` 调用 `requireSuccess` 后解析列表。 |
| `PenguinLife/Washer/PenguinLifeWasherDevices.swift` | 预设洗衣机 1101169505/1101169506/1101169507（4号-左/5号-中/6号-右） | 通过。与 Android 预设一致；无运行时新增（扫码动态机由 ScannedStore 管理）。 |
| `PenguinLife/Washer/PenguinLifeWasherUiState.swift` | 页面相位枚举、动作枚举、UI 状态字段与 `selectedSku`、底部主按钮唯一推导（加载/运行/完成/失败隐藏；忙态显示 busyLabel；提交态；比价中显示进度与价格；失败重试“重新获取价格”；继续支付/确认下单与价格拼接；loading 转圈）、状态机→UI 映射、Toast 反馈映射 | 通过（边界观察）：`penguinLifeWasherPrimaryAction` 对 `.failed` 不提供重试；比价中按钮可用性由 `canSubmit`（已选 SKU）决定；`.failed` 有设备时 errorMessage 置空走 Toast，无设备才页面显示；`checkingLocation` 复用 `.checkingDevice` 相位且显示“检查定位要求中…”；测试覆盖主要按钮分支。 |
| `PenguinLife/Washer/PenguinLifeWasherCardState.swift` | 主页洗衣机卡纯函数：无条目“—”无动作；非洗衣机品类显示标签；未登录“未登录”；运行单优先展示故障文案→剩余倒计时→“使用中”；空闲时 imei 空白提示缺设备编号，否则可打开详情；其它状态显示标签无动作 | 通过。呈现优先级明确，测试覆盖全部状态分支（故障优先、倒计时、无完成时间、非洗衣机、未登录、缺 imei）。 |
| `PenguinLife/Washer/PenguinLifeWasherViewModel.swift` | 协调器状态订阅→UI 映射；未启动/切换 goodsId 重置为加载态；Toast 反馈去重（lastFeedback）；运行态对非预设机登记扫码存储（orderId/payToken/name/createdAt）；离开页面取消比价；`start` 同 goodsId 幂等并同步映射旧状态；动作转发 | 通过。新页面订阅首帧遇到旧设备状态会重置加载态；`onScannedConsumed` 逻辑在支付成功进入 running 后登记扫码动态机，预设机不登记；`onDisappear` 只取消测价/比价，不取消支付链（符合支付跨页存续设计）；`start` 在调用 coordinator.start 后重新读取 coordinator.state 映射。 |
| `PenguinLife/Washer/PenguinLifeWasherView.swift` | 页面顶栏/滚动表单/主按钮；stale 判定；加载/失败/表单三态；设备状态色；SKU 行（名称、约 X 分钟与特性副标题、价格、单选、不可选置灰）；附加商品按分类分组行（首批/选中规格价格、说明、复选、全组单点）；主按钮 loading 占位；无障碍选中态；离开取消测价 | 发现 R9（空 selectedSku 展示附加区；空折扣串显示“¥”）。其余：`stale` 对残留其他设备 goodsId 显示加载占位；`interactive = busyLabel == nil` 在忙碌相位禁用行点击并降低透明度；`orderedAttachGroups` 保持服务端顺序；按钮 loading 槽恒宽防抖；`onAppear` 启动、`onDisappear` 取消测价。 |
| `PenguinLife/Washer/PenguinLifeWasherCardViewModel.swift` | 预设 + 扫码机设备清单；登录/登出响应（登录补刷新、登出清运行单保留设备状态）；刷新执行器；设备短状态并发（传输错误需重试、业务错误落空值不拖累整卡）；运行订单拉取（order/list→详情补完成时间→故障文案→登记单合并）；扫码登记剔除（只对服务端明确终态或业务判非删除，传输/未知状态保留）；登记订单查询（业务失败移除、传输保留）；刷新失败仍保留登记查询结果 | 发现 F13（登记订单详情缺 orderStatus 被当作非运行态删除）。其余：`own.merging(registered)` 登记单优先；`pruneScannedDevices` 顺序查询并二次确认快照未变化防误删；`refreshRunningOrders` 失败时用登记表兜底；退出登录清空内存运行单；业务失败判定用 `penguinLifeBusinessMessageOrNull != nil` 区分传输。 |
| `PenguinLife/Washer/PenguinLifeWasherSessionCoordinator.swift` | 完整状态机：进入加载三路并发与失败分流；选 SKU/附加商品重置预览旧单并保留 token；确认下单（无 SKU 提示、比价失败重测、已有单续付、否则测价建单支付）；后台单候选/5 账号截取比价（auto 预估、仅新最优跑 manual 确认、串行领取、失败跳过、进度发布、结束后后台补渠道）；测价补缺失与开关模式一致性自愈、截取会话 401 重领一次、手动重选优惠项；渠道解析（0 元优先余额否则支付宝）；建单（健康检查/同步轮询、定位检查与轮廓回退、promotions 组装、组合单详情解析、建单即登记运行单）；支付（余额直付；支付宝预支付+发起+失败/取消回退保留订单；支付状态 10 次轮询；启动 24 次轮询；详情加载失败保持运行态提示）；续付（渠道 401 重领一次、复查已支付直接启动防重复扣款、健康检查）；错误收口（PricingFailure/abort/fail，有设备内容回选程序表单 Toast，无设备加载失败落 Failed） | 发现 F11（start 与支付并发状态重置、retry 重复领 token、ensurePayMethod 宽泛重领）、F7 关联（取消误判可能使轮询走失败路径）、潜在 R（旧 `loadTask` 未在状态写入前检查取消；比价取消 `cancelPriceJob` 仅复位 compareRunning，单候选 `priceLoading` 可能残留至下次 start）。其余核心迁移：建单成功即登记运行单，支付/启动失败均保留 `createdOrder` 允许继续支付且不重复建单；`sameSelection` 栅栏确保比价结果只写回同一选择；`retry` 对齐开关模式后旧单作废；`resumeIfRepaid` 防止重复扣款；`orAbort`/`pricingStepMessage` 业务文案透传、传输回退步骤文案；`pollUntilTrue` 每次失败固定 1 秒间隔。 |
| `PenguinLife/Washer/PenguinLifeWasherStores.swift` | 运行订单登记表（密文整列存储、同 orderId 去重、损坏按空、删除）、扫码设备登记表（密文存入 goodsId/name/orderId/payToken/createdAt、同 goodsId 原位更新、删除、损坏按空）、上次 SKU 名称明文偏好 | 发现 F12（运行订单 register 注释“原位更新”与实现追加末尾不一致）。其余：密文损坏记录 storage-corrupt 并回空表；`payToken` 随密文落盘；扫码表原位更新保持格子顺序；`lastSkuName` 空白返回 nil。 |

#### 5.5.7 根目录 ViewModel / View 与出水编排

| 文件 | 审查要点 | 结论与发现 |
|---|---|---|
| `PenguinLife/PenguinLifeDispenseController.swift` | 应用级开停编排：设备格相位 idle/starting/running/stopping；按 goodsId 单任务与 token 防旧任务清理新任务；启动 = 准入（详情/分路/身份/SKU/轮廓/预同步/软占用）→ 分配 SKU→预检（渠道→积分风控→加渠道→定位提示）→解锁→msg/sync 确认→running→出水轮询（null 立即、延时、使用结束、结算、设备故障）→后付结算→idle；停止 = 取消轮询→endWater→（有 skuId 则继续 water/sync 直至结算，无则直接 idle）；异常 Toast/相位恢复 | 发现 F7（取消可能被当网络错误导致 fatal 相位提前 idle 的推断）；另有两项观察：`runStop` 中 `penguinLifeUserMessage` 恒返回非空，`settleFailedMessage` 分支不可达；`runFreshUnlock` 收到取消导致 `awaitMsgSyncAck=false` 时会弹“设备响应超时”。另有观察：准入 `resolveOutlineCoordinates` 吞取消；`runWaterAfterPayQuietPrep` 积分检查吞取消。其余：扫码设备启动后以 details 官方名刷新；resume 模式跳过 unlock 直接 running 轮询；结算成功/失败/使用结束/设备故障/设备响应超时文案齐全；旧任务取消后 `finishJob` 以 token 校验避免清理新任务。 |
| `PenguinLife/PenguinLifeBalanceCardViewModel.swift` | 会话观察；登录跃迁刷新；退出清展示并保留 isLoading；`refreshOnEntry/refreshAwait` 执行器；`refreshOnce` 加载态/成功写余额/失败清空余额并标记 refreshFailed/取消透传 | 发现 F3（退出后在途请求完成仍写回余额并展示）。其余：成功更新快照；失败清旧余额为 nil 使卡片显示“—”；取消重抛但仍通过 defer 结束 loading；本次测试集合中无该 ViewModel 的专项测试。 |
| `PenguinLife/PenguinLifeWaterCardViewModel.swift` | 会话观察；冷启动已登录触发首刷；退出重置刷新状态并清快照；筛选循环反向并持久化；`refreshOnEntry/Await` 仅登录态；`refreshOnce` 加载→仓库刷新→成功/失败清快照置失败；取消透传；`publishUiState` 基于快照与筛选本地重算统计 | 发现 F3（退出后在途刷新完成写回快照并被视图展示）。另观察：筛选持久化通过独立 Task，快速连点多任务完成顺序依赖调度；`handleSessionChange` 退出时保留 `isLoading` 继续展示加载态。其余：筛选切换不重新请求网络；测试覆盖筛选重算/退出重置/过期偏好。 |
| `PenguinLife/PenguinLifeDeviceControlCardViewModel.swift` | 设备清单=预设饮水机；转发控制器 `objectWillChange`；点击 idle 开阀 / running 结算；透出 scannedDevice 与 phases | 通过。订阅控制器 `objectWillChange` 并转发，保证嵌套 ObservableObject 刷新；非 idle/running 相位忽略点击；`preferences.usePointsDiscount` 每次开阀实时读取。 |
| `PenguinLife/PenguinLifeBalanceCardView.swift` | 余额/小票/积分三列；登录且（加载或未完成首刷）显示扫光；未登录显示“—”；小票分转元格式化；积分整数文本 | 与 F3 关联：数值展示未按 `isLoggedIn` 屏蔽，退出后在途结果可被展示。布局与加载占位逻辑通过；`FlashMetricColumn` 三列等宽。 |
| `PenguinLife/PenguinLifeWaterCardView.swift` | 筛选标题+今日/昨日/近 7 天三行（次数/水量/金额）；点击卡片循环筛选；未登录/未首刷扫光；数据缺失“—” | 与 F3 关联：`showValueLoading` 仅控制扫光，退出后若 `stats` 被在途任务写回仍显示数字。其余：金额/水量格式化由纯函数保证；点击整卡触发筛选；表头与首列宽度固定防布局抖动。 |
| `PenguinLife/PenguinLifeDeviceControlCardView.swift` | 第一格扫一扫或扫码出水设备相位；后续预设饮水机格；相位图标（starting/stopping 转圈、running 水滴实心+扫光、idle 空心水滴）；可点击仅 idle/running；无障碍文本包含设备名与相位文案 | 通过。第一格仅当扫码设备相位非 idle 时替换扫一扫入口，结算后恢复；`FlashQuickCell` 禁用阻止点击并保留相位展示；文案“解锁中/点击结算/结算中”与 Android 对照一致。 |

### 5.6 Xinghuo

| 文件 | 审查要点 | 结论与发现 |
|---|---|---|
| `Xinghuo/Remote/XinghuoApiConfig.swift` | 星火 HTTP 根地址（明文需 ATS 例外）、接口路径（login/machine list/select/bind）、Bearer 与 JSON 头、token 字段名 | 通过。路径与 Android 一致；基础地址为 HTTP IP:9527，依赖 Info.plist ATS 配置（工程配置项，非本文件逻辑）；`fieldToken` 用于登录响应解码。 |
| `Xinghuo/Remote/XinghuoError.swift` | business/network 分类、`messageText`/`errorDescription` | 通过。业务文案与网络文案分离；`LocalizedError` 输出原文，`OperationTrace.describe` 可直接获得。 |
| `Xinghuo/Data/XinghuoUserMessage.swift` | 统一网络失败文案、业务错误透传、其它错误回落网络文案 | 通过。`.business` 原文直接展示；`.network` 与未知错误统一“网络异常，请稍后重试”。 |
| `Xinghuo/Core/XinghuoSession.swift` | 会话模型（token/account/isLoggedIn）、Holder 锁、水合门控 20 ms 轮询 3 秒超时、取消提前退出 | 通过。Holder 提供同步 session 供拦截器读取；`awaitHydration` 超时返回 false；`markHydrated` 幂等；无观察者机制。 |
| `Xinghuo/Remote/XinghuoEnvelope.swift` | 信封 code/msg/data 解码（手写宽松字段）、code 0 成功 / 401 未登录、`requireOk` 业务文案缺失回落“操作失败”、`requireData` 缺 data 抛业务错误、解析失败抛网络错误 | 通过。`data` 存在时尝试解码 `JSONValue`，失败归 nil；`msg` 非空字符串未 trim（空白文案原样透出，可能显示空白提示，属边界小问题）；`requireData` 使用 `PenguinLifeJson.decode(from: JSONValue)` 受 F9 精度影响（星火设备 id 通过 `flashRequiredInt64` 直接解码，通常不经过 Double）。 |
| `Xinghuo/Remote/XinghuoDtos.swift` | 登录请求、设备列表项（id/machine_id/shop_id/code_type）、列表 data（整体解码失败给空列表）、select/bind 请求与绑定返回、会话对象 DTO（token/shop_id/machine_id/qr_upload_id） | 通过（观察 R12）：列表整体解码失败回落空数组会触发“未绑定→自动绑定”路径；`id` 必填 `flashRequiredInt64`；字符串字段缺失默认空串；JSON 键 snake_case 映射正确；`XinghuoMachineListDto` 注释与错误处理一致。 |
| `Xinghuo/Remote/XinghuoAuthInterceptor.swift` | 等待 Holder 水合（3 秒超时日志）、读取并 trim token、非空注入 `Authorization: Bearer <token>`、无 token 匿名 | 通过。等待超时后按内存会话继续；仅注入头不修改其他请求内容；无 token 不带 Authorization。 |
| `Xinghuo/Remote/XinghuoRemoteDataSource.swift` | 四端点封装、传输结果包装、`CancellationError` 透传为 failure | 通过。非取消异常统一 `Result.failure`；薄封装无业务判断。 |
| `Xinghuo/Remote/XinghuoApiClient.swift` | JSON 编码请求、GET machine/list、POST login/select/bind、Bearer 注入、超时 10 秒、Cookie 关闭、URLError.cancelled 与 CancellationError 均转 CancellationError、非 2xx 抛 XinghuoError.network、响应信封解码失败网络错误、日志 | 通过（观察 R12）：HTTP 401 按网络错误处理；请求编码失败映射网络错误“请求编码失败”；`makeRequest` 未显式设置 Accept，与 Android 是否一致待确认（服务端按 JSON 响应）；`baseURL.appendingPathComponent` 路径拼接测试已验证。 |
| `Xinghuo/Data/XinghuoPreferenceKeys.swift` | 开关（明文）、账号/密码/token（密文）偏好键名 | 通过。键名与 Android 对应语义；密码与会话 token 分键存储。 |
| `Xinghuo/Data/XinghuoSettingsState.swift` | 开关 + 会话合并状态结构 | 通过。纯数据模型。 |
| `Xinghuo/Data/XinghuoLocalDataSource.swift` | 开关读写；登录信息三键分别加密保存；保存后同步 Holder 与内存状态；三键均缺失视为未登录不写盘；任一解密失败视为损坏并清空凭据（保留开关）；清除认证将三键写空串而非删键；`storedCredentials` 要求账号与密码非空白 | 通过（观察项）：`decodeAuth` 损坏时先 `clearAuth()` 发布空会话再按磁盘开关发布一次，状态最终正确；`saveEnabled` 与 `saveLogin` 读 `settings.enabled` 后分别加锁，存在并发交错丢失风险（当前设置操作主线程串行）；`decrypt` 的 Keychain 错误会归为损坏（见 F6）。 |
| `Xinghuo/Data/XinghuoRepository.swift` | 仓库协议：settings、setEnabled、login、logout、ensureSessionToken 语义 | 通过。协议注释明确“服务端无注销、token 不作废”与“ensureSessionToken 有则复用/无凭据报错/有凭据自动重登”。 |
| `Xinghuo/Data/XinghuoRepositoryImpl.swift` | settings 读取、setEnabled 持久化、login（trim 账号、请求、requireOk、解析 token 非空校验、保存账号/密码/token）、logout 清凭据、ensureSessionToken（内存 token 优先；否则读取保存凭据自动 login；错误日志与透传） | 发现 F1 关联（缓存 token 优先导致 401 重登无效）、F16/R 关联（无并发单飞、无登出代次校验）。其余：密码不做 trim 合理保留原值；login 校验 token 空白抛“登录失败，请重试”；`decodeToken` 从 `data.token` 取 `primitiveContent`；`ensureSessionToken` 登录后返回 Holder 当前 token。 |
| `Xinghuo/Data/XinghuoWasherPayTokenProvider.swift` | 截取开关读取；`prepareTokenSource` 解析常用设备清单找目标机（machine_id==goodsId 且 code_type 为 NQT/IMEI）→找不到则用 IMEI 自动绑定（名称优先设备名否则“洗衣机”+goodsId 后 4 位，category“洗衣机”，shopId=orgId 或空串）→返回可重复 select 的 TokenSource；`acquireToken` 调 machine/select 校验返回 token 非空；`authorized` 信封 401 时调用 ensureSessionToken 重试一次；所有失败转用户文案（业务保留原文、其余网络文案） | 发现 F1（401 重登未实际刷新 token）、R12 关联（列表整体解码空触发自动绑定）。其余：NQT 与 IMEI 两种绑定形态；缺 IMEI 自动绑定报“设备信息缺少 IMEI，无法自动绑定星火助手”；`machine/select` 返回空 token 报“获取洗衣会话失败，请重试”；`userFacingError` 将非业务错误统一包装为 `.business(网络文案)` 以满足协调器文案约定；取消透传；测试覆盖绑定选取/自动绑定/缺 IMEI/空 token/传输失败/源复用，但契约假仓库掩盖真实重登缺陷。 |
| `Xinghuo/Settings/XinghuoSettingsViewModel.swift` | UI 状态（enabled/session/账号密码输入/isLoggingIn）；开关异步保存；输入修改；登录校验空白并防 `isLoggingIn` 重入；成功更新会话、失败 Toast 服务端文案并复位 loading；退出清表单/复位开关与会话；消息 Toast | 通过（观察 R 级安全性）：登录成功后未清空密码输入（内存中保留原密码，界面切换为已登录行；登出时清空）；登录/退出按钮由视图禁用/切换，状态方法本身无代次校验（与 F16 关联的并发登出/重登场景）。测试覆盖主要成功/失败/空白输入/退出。 |
| `Xinghuo/Settings/XinghuoSettingsSectionView.swift` | 分区标题、启用开关、开启时显示登录表单或已登录账号与 Token 行、账号密码输入（SecureField 密码）、登录按钮禁用条件与 loading 文案、Token 点击复制、登出按钮 | 通过。密码使用 `SecureField` 遮蔽；账号输入未 trim 显示原值，仓库提交时 trim；Token 复制前校验非空白并 Toast“已复制”；启用关闭时隐藏登录信息（与开关语义一致）；组件样式与通用表单一致。 |

### 5.7 Shower

| 文件 | 审查要点 | 结论与发现 |
|---|---|---|
| `Shower/Data/ShowerConfig.swift` | ntu-shower 根地址、设备 id、WSS 地址、全部 REST 路径与超时/重连/心跳参数、头部与字段常量；OAuth 公共客户端常量（issuer、client_id、自定义回调 scheme/path、scope、resource、各端点与参数名、token type hint）；`matchesRedirectUri`（scheme 小写匹配、host nil、path 精确、fragment nil） | 通过。OAuth 常量符合 PKCE 公共客户端配置，回调地址 `com.ryanliu.flash:/oauth2redirect` 与 Info.plist scheme 对应（工程配置）；`matchesRedirectUri` 允许查询参数但拒绝 fragment、userInfo/其他路径，校验严格。 |
| `Shower/Data/ShowerModels.swift` | 通用成功文案、失败文案（业务错误 trim 非空透传否则网络文案）、业务/超时错误类型；OAuth 会话模型（缺失字段空串、isLoggedIn 双 token 非空、accountLabel 昵称（用户名）组合）；账密对模型；密码规则 6 位 ASCII 数字与输入规范化（全角转半角、只留 ASCII 数字、截断 6 位）；喷头状态模型；Hold/Resume/WaterAction 枚举；水控状态低 3 位有效、bit0 授权、已知范围校验；操作结果文案按状态区分；偏好键 | 通过。密码规范化与 Android 对齐并覆盖全角；状态位运算使用 `status & ~0x07 == 0` 判断未知位；授权状态需已知且 bit0；打开特殊状态 3 与关闭特殊状态 2 文案正确；`accountLabel` 直接使用原始 `name/username`（若含首尾空白会原样展示，但因 hasName 基于 trim 判断，纯空白名称不会进入组合）。 |
| `Shower/Data/ShowerJsonSupport.swift` | `Any?` 弱类型读取 string/int/bool/object/array，区分 NSNumber 布尔（CFGetTypeID）与数字，数字转字符串整数范围判断，字符串转 Int | 发现 R14（`Int(Double)` 上界允许 2^63 触发陷阱）。其余：NSNull 返回 nil；布尔与数字区分；字符串布尔仅接受精确 `"true"/"false"`；数字转字符串大数退化为 `String(Double)`（与 F9 同类精度风险，浴室字段多为状态/门号）。 |
| `Shower/Data/ShowerPkce.swift` | 32 字节 verifier、24 字节 state、SystemRandomNumberGenerator、base64url 去填充、S256 challenge（SHA256 UTF-8） | 通过。使用系统安全随机数；输出长度符合 RFC 7636（43 字符 verifier）与足够熵 state；测试覆盖 RFC 7636 附录 B 向量与 URL 安全字符集。 |
| `Shower/Data/ShowerConcurrency.swift` | `ShowerAsyncMutex` FIFO 异步互斥（NSLock + CheckedContinuation 队列）；`ShowerBootstrapWaiter` 一次性结果等待器（首个结果生效、后续忽略、已完成后等待立即返回） | 通过（观察 R13）：互斥队列在释放时直接把所有权交给下一个等待者，无丢失唤醒；等待 continuation 不感知任务取消，取消后的临界区仍执行一次；Waiter 的完成结果永久保留，重复 complete 被忽略，适合单次引导。 |
| `Shower/Data/ShowerHTTPClient.swift` | 可选会话注入（等待水合 3 秒超时日志）、Bearer 头注入、401 且携带 Bearer 时调用 tokenRefresher 刷新并仅重试一次、匿名 401 不刷新、重试仍 401 不再次刷新、URLError.cancelled 转 CancellationError、非 HTTP 响应抛 badServerResponse | 通过。刷新器以失败请求的 accessToken 作为参数防止并发重复刷新（由 AuthRepository 互斥与比较 token 保证）；重试请求替换 Authorization；仅抛 `URLError(.cancelled)` 转换，其它传输错误原样抛出由上层映射；测试覆盖会话/匿名/水合超时/刷新成功/刷新失败/匿名 401/重试 401 不再刷新。 |
| `Shower/Data/ShowerLocalDataSource.swift` | 会话与账密 Holder（锁 + 水合标记）、本地数据源同步水合（解密 JSON、损坏清空并发布空）、保存会话（非登录态清键发布空）、保存账密（空列表删键否则加密）、CurrentValueSubject 发布、日志 | 通过（观察项）：解密失败视为损坏并清空本地数据；`ShowerLocalDataSource.hydrate` 损坏时 `clearCredentials` 内部发布一次空，再 publish(loaded) 第二次，最终状态正确；保存失败（加密抛错）不更新内存状态；Holder 水合标记设置但账密 Holder 无等待方法（启动同步水合后使用）。Keychain 错误归类风险见 F6；并发写无锁保护（设置主线程调用）。 |
| `Shower/Data/ShowerLiveMapping.swift` | WSS/HTTP JSON 解析：消息对象、类型、clockSkew 校准（payload.at RFC3339）、door.update 载荷（doors 缺失返回空）、device.update online、doors 解析（缺 door_no 忽略、默认 state=free、certno 空串、时间 RFC3339 秒、按 doorNo 升序）、RFC3339 解析（带/不带小数秒）、设备列表在线匹配 device_id、doors 响应解析、未知 JSON 日志 | 发现 F15 关联（door.update 缺失 doors 返回空列表被上层直接覆盖）。其余：时间解析器每次调用新建两个 ISO8601DateFormatter（性能观察项）；`parseDeviceOnline` 找到首个匹配返回其 online（可能为 nil，不继续找重复项）；解析错误或非数组返回空列表并记录日志。 |
| `Shower/Data/ShowerLiveStateStore.swift` | 六个 CurrentValueSubject（连接、在线、门列表、时钟偏移、首刷完成、刷新失败）、串行发布快照、刷新结果发布、NSLock | 通过（观察 R11）：发布在锁内同步 send，当前订阅者均为异步序列任务消费，无重入；一次快照分多个 subject 发送，订阅者可能看到短暂中间态，但 CardVM `publishState` 每次读取全部最新值并判等，最终一致。 |
| `Shower/Data/ShowerLiveDataSource.swift` | WSS 会话完整生命周期：策略/前后台门控；强制重连返回 Waiter；网络切换重置退避；后台暂停并失败 Waiter；连接代次隔离；连接建立后取 devices/doors 快照（版本栅栏防覆盖推送）；引导截止 10 秒超时清理并静默重连；接收循环/30 秒 ping 循环；增量消息 door.update/device.update；device 离线清空门列表、恢复在线且门为空触发快照核对；引导完成重置退避并释放 Waiter；断线标记失败并按 1–30 秒指数退避静默重连；连接/断开状态发布 | 发现 F15（部分 door.update 清空门列表；引导超时不发布断开状态）。其余观察：初始快照两请求顺序执行且两侧都失败时等待 10 秒超时才重连；`reconcileSnapshot` 仅在策略允许、前台、已完成首刷且无在途时执行，否则静默返回成功（健康判断保证正常路径不会误报）；`handleSocketFailure` 先失败 Waiter 再走断线重连；`onSocketGone` 仅在策略+前台时重连且不递增 generation（依赖 socketTask 非空守卫防重复回调）；`publishState` 在锁外发送 subject；`ShowerWebSocketDelegate` 正确转发 open/close/error；`URLSession` 每连接独立 delegate 并随旧连接失效。 |
| `Shower/Data/ShowerRemoteDataSource.swift` | 命令信封 `status/reason_code/terminal_message` 严格 status 解码、toastText 单行归一与回落、problem+json `detail` 解析；GET 原始体、GET 404→nil、POST JSON、原始 POST、非 2xx 抛业务错误 detail 或网络文案、水控 open/close/status；路径相对 URL 解析拒绝前导斜杠 | 通过。非 2xx 尝试解析 `detail` 作为业务文案，解析失败回退网络文案；`postJsonRaw` 空体写 `{}`；`toastText` 将换行/回车替换为空格并压缩空白，空 terminalMessage 回落 fallback（协调器传空串后自行回落“操作成功”）；`ShowerApiEnvelope` 必填 status 缺失抛解码错误（归类网络文案）。 |
| `Shower/Data/ShowerRepository.swift` | 仓库协议全部发布流/命令/会话控制；实现委托远端与 Live；assignDoor/settleDoor（trim 学号、密码原样、返回 toastText）；waterOpen/Close 校验 ok 并取 terminalMessage 或 reasonCode 抛业务错误；waterDoorStatuses 解析 boards[].doors[]（door_no/status，跳过不完整项）；refreshHoldStatus（404→none、解码 state、更新 holdState）；setHold/resumePower 解码并更新 holdState；前后台/网络转发；beginLiveBootstrap 策略允许+强制重连；awaitLiveBootstrap 独立超时任务并映射 URLError.timedOut；reconcile；其他内射流 | 通过（观察项）：`refreshHoldStatus` 非 404 非 2xx/未知 state 抛业务错误（未知 state 文案含英文原值，可能直接展示给用户）；`resumePower` 成功固定将 holdState 置 none（即使 outcome 为 not-holding，语义上未在延长也等价 none）；`awaitLiveBootstrap` 超时与 Live 内部截止竞态由 Waiter 首结果决定；`requireOk` 空 terminalMessage 与空 reasonCode 组合产生空消息业务错误，最终展示网络文案（与 Android 行为需核对）；`holdStateSubject` 从调用线程同步发送，当前由主线程 VM 调用。 |
| `Shower/Data/ShowerAuthRemoteDataSource.swift` | 授权码兑换/刷新令牌按 RFC 6749 表单提交（grant_type/code/code_verifier/redirect_uri/client_id/resource），刷新含 refresh_token/client_id/resource；parseToken 校验 access/refresh 非空与 token_type 为 Bearer；fetchMe 用 Bearer 请求项目 `/api/v1/auth/me` 校验 subject/username、name 空白回落 username；revoke 按 RFC 7009 表单（token/token_type_hint/client_id）；oauthError 取 error_description 优先 error；resolve 相对 URL | 通过。与外部提交 `d2f5c50` 的 OAuth 原生应用标准一致；读取响应原文非 2xx 解析 oauthError；`fetchMe`/revoke 使用不带会话注入的独立 HTTP 客户端；测试覆盖表单字段、Bearer、错误描述回落、token_type 校验、profile 缺失、revoke 表单与失败。 |
| `Shower/Data/ShowerAuthRepository.swift` | PKCE 授权 URL 生成（state/verifier 保存、query 参数顺序无关）、回跳处理（只接受登记回调；RFC 9207 iss 必须匹配；error 拒绝；state 一次性精确匹配、code 非空；失败/过期提示；启动后台 Task 兑换）、兑换→fetchMe→失败撤销 refresh token→保存会话→成功消息；刷新令牌互斥、按失败 token 去重、轮换保存保留 profile、代次校验、失败清会话并提示过期；logout 清 pending、递增代次、互斥清本地、异步撤销 refresh token；消息 PassthroughSubject | 发现 F4（任意刷新失败清会话）、F16/R13（旧授权完成覆盖新登录；refreshMutex 不感知取消）。其余：过期/失败文案区分“登录请求已失效，请重新登录”与“登录失败，请重试”/“登录已失效，请重新登录”；logout 本地清除完成即返回、远端撤销失败仅日志；测试覆盖 URL 参数、iss/state/code/error 校验、忽略未知回跳、兑换失败、profile 失败回滚撤销、刷新轮换/去重/并发单次/登出；测试同时固化了 F4 行为。 |
| `Shower/Home/ShowerDoorActions.swift` | 点击决策：free/selected 且未配置（登录+账密组非空）→提示配置；离线→none；选首个未被占用（busy 集合 + 其它门 active 状态且 certno 匹配）的账密对→assign，全占用→allPairsBusy；active 且在线且 certno 匹配自己的账密→settle，否则 none；活跃态集合 waiting/bathing/paused 与 assignable free/selected；时长格式 X分Y秒 / Y秒；占用时长 max(serverNow-openTime,0) 且仅活跃且 openTime>0 | 通过（观察项）：`resolve` 先判未配置再判离线，离线未配置时仍弹“请先配置”提示（与测试预期一致）；账号占用比较使用未 trim 的 `pair.studentId` 与 `door.certno`，保存时学号已 trim，服务端 certno 与保存值一致；`assignedDurationSeconds` 与进度计算共用。 |
| `Shower/Home/ShowerHomeMessageBus.swift` | Toast 消息总线 PassthroughSubject、空白消息丢弃与 trim、对外 AnyPublisher | 通过。空白消息不广播；发布者线程由调用方保证（协调器/VM 主线程调用）；无缓存。 |
| `Shower/Home/ShowerStatusPresentation.swift` | 状态颜色表浅/深色（free/selected/waiting/bathing/paused/repair/disabled 及未知回落 disabled）、动态色解析、暂停/行动/保持边框色；内容槽相位（加载/文案/网格）推导；单元格视觉参数（mine、水控描边、扫光/转圈、点击可用、无障碍描述含分配时长与处理中后缀）；圆环进度（20 分钟封顶）；状态图例映射（未知原样） | 通过。`isMine` 要求 certno 非空白且属于配置账密；水控描边仅“已授权且非本人且非占用态”；加载优先于失败/离线/空列表；`resolveCell.clickEnabled` 仅排除进行中，离线和点击决策为 none 的可点状态仍为 true（对应 R 观察：UI 表现为可点但点击静默，见协调器 `testClick_unconfiguredOrOfflineBlocked`，与 Android 视觉一致需实机核对）；颜色表与测试一致。 |
| `Shower/Home/ShowerSessionCommandCoordinator.swift` | 主线程 onDoorClick（待处理门忽略、同步检查+标记、分配/结算/未配置/全忙提示）；assign 流程（标记 pending 门+学号→请求→成功立即提示并等待实时帧确认占用，轮询 20 ms 最长 5 秒，超时释放；失败立即提示并释放；每次 release 清 pending）；settle 流程（标记门→请求→成功/失败提示→释放）；反馈文案默认“操作成功”；长按水控（门禁：门/水勿并发；缓存状态已知按授权位决定开关，未知按占用态决定；请求成功读板刷新并据读回状态生成文案，失败提示；读板失败保留旧状态）；pending 状态发布 | 通过（观察项）：assign 在服务端成功后保持学号占用至实时帧确认或 5 秒超时，超时后即使服务端实际已占用也释放（防重复分配依赖下一帧/服务端拒绝）；settle 响应成功即释放 pending，推送抵达前可再次点击同一仍活跃门触发重复结算请求（潜在重复请求风险，Android 是否相同待核对）；长按请求成功但读板失败使用旧缓存生成文案（测试已固化“回退文案”）；任务不保存句柄、无取消，随 coordinator 存活；测试 22 项覆盖主要分支。 |
| `Shower/Home/ShowerStatusRefreshCoordinator.swift` | 注入 live ensure handler（主线程异步触发 refresh）；`refresh` 经 RefreshExecutor 单飞；健康（已完成首刷、未失败、socket 已连接）时调用 `reconcileLiveState()`；不健康时 `awaitBootstrapWithInFlight`：置 inFlight、清失败标记、让出调度 1 ms、互斥创建 Waiter（`beginLiveBootstrap`）、等待仓库超时结果、失败应用 liveRefreshFailed；defer 清 inFlight | 通过（观察项）：健康状态下 reconcile 失败仅返回失败、不标记 `liveRefreshFailed`，界面继续显示既有网格（测试 `testHealthySession_reconcileFailure_retriesWithoutMarkingLiveFailed` 固化该设计）；不健康路径先发布 loading 再互斥开始引导；`awaitBootstrapWithInFlight` 的 1 ms 延迟为让出 UI 帧；RefreshExecutor 对 URLError 超时按 1s/3s 重试；setHandler 在 init 设置，容器启动顺序保证。 |
| `Shower/Home/ShowerStatusCardViewModel.swift` | UI 状态快照（首刷、inFlight、失败、在线、门、时钟偏移、账密、hold、pending 门、水 pending 门、读板状态、相位）；11 条异步序列观察 + 消息总线订阅（主线程 Toast）；`publishState` 判等更新；`refresh()` 并行触发状态刷新与 hold 状态拉取；`toggleHold` 防重入：先查 hold 状态，none→setHold，其余→resumePower，按返回状态/结果提示，错误提示并保持原 hold；静态文案生成 | 通过（观察项）：11 个观察 Task 初始各自触发一次 `publishState`，判等避免重复赋值；`refresh` 中 hold 拉取失败静默仅日志；`toggleHold` 请求期间所有状态（含刷新）可并发调用 `refreshHoldStatus` 竞争写 holdState，最终以较晚返回者为准（低概率显示回退）；测试覆盖各 hold 状态/失败/重入/刷新/状态映射。 |
| `Shower/Home/ShowerDoorRingView.swift` | 38pt Canvas 圆环（径向渐变底盘、0.7 透明轨环、外描边红=本人优先于紫=水控授权、进度弧/不确定旋转弧）、门号文本、40pt 宿主、点击/长按互斥手势、无障碍标签、过渡动画 | 通过（可访问性发现）：`.accessibilityElement(children: .ignore)` 仅设置 label，未提供 `.accessibilityAction` 或按钮 traits，VoiceOver 用户无法触发点击与长按动作（属平台可访问性缺口，P2 级建议）；进度弧 `clockwise:false` 与 Canvas 坐标方向需实机确认视觉方向（推断）；不确定弧 90°、0.7 秒线性旋转、`TimelineView` 暂停逻辑正确；手势 `LongPressGesture.exclusively(before: TapGesture)` 长按优先、轻点触发点击。 |
| `Shower/Home/ShowerStatusCardView.swift` | 卡片容器（hold 状态边框色）、整卡长按切换 hold（触觉反馈）、内容槽 loading 扫光/文案（含 user-message 日志）/门网格、网格 `TimelineView` 每秒计算 serverNow（epoch - clockSkew）、按门构建单元格可视参数并传递动作、`onAppear` 刷新 | 通过。网格相位允许子视图命中，非网格相位关闭内容命中但整卡长按层仍生效（loading/失败态也可长按切换 hold）；`contentShape` 保证空白区域长按；门单元格 `ForEach(id: doorNo)`；`serverNow` 向下取整秒；相位切换与 hold 状态有动画。 |
| `Shower/Home/ShowerAppForegroundWatcher.swift` | 注册默认网络变更转发（仅一次，幂等）、转发到仓库 `onDefaultNetworkChanged`、启动设前台、`setForeground` 透传 | 通过。`networkHandlerId` 防止重复注册；闭包强引用 repository（容器共享）；未在析构移除（进程级单例）。 |
| `Shower/Settings/ShowerSettingsViewModel.swift` | UI 状态（登录态/账号标签/账号 ID/账密草稿/保存中）；草稿操作（学号修改、密码规范化、增行、删行、拖拽换位越界忽略、完成行过滤学号 trim+6 位数字密码、草稿快照）；观察 messages/credentials/session 异步序列并发布状态；授权登录生成 URL 发浏览器；登出清会话保留账密；保存账密（防重入、捕获草稿快照、期间编辑不进入本次保存、成功/失败提示、defer 复位 saving） | 通过（观察项）：保存后草稿保留不完整行（仅持久化过滤后的完整行，界面输入不自动清理，测试已固化该草稿行为）；保存期间输入仍可修改（快照语义已测试）；登录无防重入但仅生成授权 URL；复制账号 ID 需已登录且非空；测试 18 项覆盖草稿/保存/登录/登出/复制/状态更新。 |
| `Shower/Settings/ShowerSettingsSectionView.swift` | 分区标题、账号行（未登录“未登录”/登录显示 accountLabel；按钮登录/退出）、账号 ID 行（登录显示，点击复制，空白禁用）、账密行（拖拽把手、学号输入、密码输入、删除按钮；按宽度比例分配学号/密码列；拖拽越过行高换位并调整偏移）、操作行（添加账号/保存等宽，保存中禁用并显示“保存中…”）、messages 与 browserUrls `.task` 观察并 Toast/`openURL` | 发现 F5（密码使用 `FlashOutlinedField` 明文显示且键盘 `.numberPad`，Android 为密码遮蔽的数字密码键盘）。其余：`pairRows` 使用索引作为 `ForEach` id，重排/删除时依赖绑定读取 viewModel 当前数组，文本输入焦点可能随索引复用而漂移（体验观察）；拖拽手势 `minimumDistance: 0` 在把手上按下即进入拖拽态；browserUrls 通过系统 `openURL` 打开授权页。 |

### 5.8 测试

说明：以下按 `ios/FlashTests` 38 个文件逐一核对测试主题（依据文件内 `func test` 名称、文件结构与支撑桩静态阅读），并标注针对本次发现的主要覆盖缺口。

| 测试文件 | 用例数 | 覆盖主题 | 缺口/观察 |
|---|---:|---|---|
| `TestSupport.swift` | 0（支撑） | `StubURLProtocol` 顺序响应队列与请求记录（含流式请求体读取）、`URLRequest.formFields()` 表单解码、`makeStubPenguinLifeRemote()`（已水合 Holder）、`makeTestPreferences` 独立套件 | 桩默认队列耗尽返回 500；不校验请求头；不模拟网络取消/延迟/流式响应；无并发请求顺序控制。 |
| `XinghuoTestSupport.swift` | 0（支撑） | 透传密文桩 `XinghuoPassThroughCipher`、构造星火 URLProtocol 远端、请求 JSON 体解析 | 透传桩不校验密文前缀以外安全性；无星火 SessionHolder 水合控制辅助。 |
| `ShowerTestSupport.swift` | 0（支撑） | 透传计数密文桩、消息收件箱（锁保护）、`ShowerTestGate` 异步门控、`showerWaitUntil` 主线程轮询等待、`ShowerFakeRepository` 可编程结果/门控/引导 Waiter 控制等 | 假仓库未覆盖真实 `ShowerRepositoryImpl` 组合；WSS 仅单元级测试，无真实网络 WebSocket 行为测试。 |
| `PenguinLifeBalanceRepositoryTests.swift` | 3 | 余额三字段解析、缺失字段映射 nil、业务错误（非 0 码）失败 | 未覆盖 data 缺失/null 时的错误文案、大数值字段。 |
| `PenguinLifeDispenseAdmissionTests.swift` | 14 | 设备路由可用/软占用/硬拦截/服务端文案优先/码表文案、后付身份校验失败项、Fresh 软占用拦截、Resume 通过、extAttr 解析（flowmeter/价格）、饮水 SKU 选择、unlock DTO 缺字段抛错、waterSync 弱 amount、orderSync 弱 code | 未覆盖准入流程的取消路径、轮廓解析失败回退与日志、`resolveWaterAdmissionMode` 全部分支（workStatus 2/3/其它）的直接测试。 |
| `PenguinLifeDispenseControllerTests.swift` | 11 | Fresh 开停结算回 idle、准入拦截提示、软占用拦截、预同步 busy、Resume 跳过 unlock、积分风控降级/启用、后付渠道失败、msg 同步确认超时失败、结算使用 creating 单号并轮询 order/sync、设备故障回 idle | 未覆盖取消正在运行任务（stop 取消旧轮询）竞态、主轮询 `waterSync` null 立即重试、`endWater` 失败文案、`awaitMsgSyncAck` 取消分支、积分检查异常/取消分支、`runAfterPaySettlement` 重试耗尽。 |
| `PenguinLifeScanQrParserTests.swift` | 4 | 根域/子域、伪装后缀拒绝、NQT→IMEI→SN 优先级、空值跳过与 trim | 未覆盖非法 URL、大小写 host、重复 query 同名多值、URL 编码值。 |
| `PenguinLifeSignCalculatorTests.swift` | 4 | 已知签名向量、路径补斜杠、token/timestamp 变化、orderRiskSign 风控字段依赖 | 未覆盖空 token 默认签名、默认参数路径、签名 hex 长度字符集校验。 |
| `PenguinLifeUserMessageTests.swift` | 4 | 业务错误透传、空白业务消息回落网络文案、网络错误隐藏技术串、未知错误归类网络文案 | 未覆盖 `notLoggedIn`/`invalidSmsCode` 分类与空白值。 |
| `PenguinLifeWasherCardStateTests.swift` | 8 | 缺条目、非洗衣机、未登录、空闲有 imei/缺 imei、故障优先、剩余时间、无完成时间“使用中” | 未覆盖空闲非空闲标签（已停用等）与卡片动作 none 的全枚举。 |
| `PenguinLifeWasherPrimaryActionTests.swift` | 7 | 加载无按钮、估算价确认文案、比价进度与价格、失败重试、待支付继续支付、忙态禁用、提交态覆盖 | 未覆盖比价无价格文案、已选 SKU 才可用、`retryPrice`/`confirm` 动作类型直接断言。 |
| `PenguinLifeWasherTimeTests.swift` | 4 | 倒计时 mm:ss、过期截 0 与 nil、完成时间非法/空白拒绝、同秒解析往返 | 未覆盖时区边界与 1 小时以上分钟数格式。 |
| `PenguinLifeWaterCardViewModelTests.swift` | 3 | 筛选循环本地重算并持久化、退出重置快照与展示、过期筛选偏好回落全部 | 未覆盖登录跃迁刷新、失败清快照/失败标记、取消分支、**退出时在途刷新完成后写回（F3）**。 |
| `PenguinLifeWaterDetailCacheTests.swift` | 8 | 读写往返、缺失 nil、LRU 淘汰与提升、磁盘跨实例、损坏忽略、清空内存磁盘、水量 ml/金额计算 | 未覆盖单条损坏跳过其余保留、容量边界 64/65、并发 actor 调用。 |
| `PenguinLifeWaterPaginationTests.swift` | 7 | 短页停止聚合、满页+最早越窗停止、详情失败整次失败、详情重试一次、缓存复用、超过最大页失败、清缓存 | 缺口：**未覆盖 `order/list` 返回业务错误信封（code≠0）应失败（F2）**；未覆盖重复 ID 去重、无 id 项、边界时间 tomorrowStart、取消。 |
| `PenguinLifeWaterPollTests.swift` | 7 | null 数据立即继续、设备故障、结算态有用量/无用量、其它状态延时、积分 promotion 开关、msg 成功判据 | 未覆盖未知 status 为 nil 的延时分支、identify 空白、amount 非法字符串。 |
| `PenguinLifeWaterStatsTests.swift` | 7 | 本地午夜边界、今日/昨日拆分、多笔累加、窗口外忽略、创建时间解析、格式化、筛选循环反向顺序 | 未覆盖跨月/闰年边界、纯空白偏好、金额带￥前缀解析（在仓库测试外）。 |
| `PenguinLifeWaterSyncRepositoryTests.swift` | 8 | unlock 表单与风控头、缺 data 失败、缺 msgId 失败、msgSync null、waterSync 解析、preSync null 失败、endWater 字段、afterPay creating 与 orderSync | 未覆盖 `awaitMsgSyncAck` 超时/成功/取消、`orderSync` 失败重试、`requireSuccess` 业务失败分支。 |
| `ShowerAuthRemoteDataSourceTests.swift` | 10 | 授权码兑换/刷新令牌 RFC 6749 表单、oauth 错误描述回落、token_type 与缺字段校验、fetchMe Bearer 与姓名回落、profile 缺失失败、RFC 7009 revoke 表单与 HTTP 失败 | 未覆盖网络传输失败、响应解析非法 JSON、resource 参数缺失边界（已断言存在）。 |
| `ShowerAuthRepositoryTests.swift` | 16 | PKCE URL 构建、回跳兑换持久化、state/issuer/缺参/error/未知回跳/兑换失败/profile 失败撤销/刷新轮换/旧 token 去重/刷新失败清会话/登出/并发刷新单次/登出清 pending | 未覆盖旧授权任务晚到覆盖新登录（F16）、刷新保存失败、登出后旧刷新代次丢弃、消息线程归属；`testRefreshSession_failureClearsSessionAndEmitsExpiredMessage` 固化了 F4。 |
| `ShowerDoorPresentationTests.swift` | 20 | 相位加载/失败/离线/空列表/网格、点击未配置/离线/首选空闲账号/selected/占用集合/全部占用/仅本人结算/非动作态、时长格式与非负、进度封顶、图例与未知回落、单元格本人时长/水控描边条件/进行中状态与无障碍后缀、浅深色表与动态色 | 未覆盖 `showAssignedDuration` 非活跃态、`isMine` 空白 certno、水控描边与本人优先级视觉、`clickEnabled` 在离线/未配置仍为 true 的显式断言。 |
| `ShowerHTTPClientTests.swift` | 7 | 会话 Bearer、匿名、水合超时、401 刷新一次后重试、刷新失败不重试、匿名 401 不刷新、重试 401 不再刷新 | 未覆盖 URLError.cancelled 转 CancellationError、非 HTTP 响应、刷新返回会话与失败 token 比较（属于 Repository 测试）。 |
| `ShowerLiveTests.swift` | 14 | 消息对象解析失败、clockSkew 计算与坏 at、RFC3339 带/不带小数、doors 解析排序/缺 doorNo、device.update online、设备列表匹配、doors 响应解析、StateStore 发布与失败结果、handleMessage 门更新/离线清门/缺 online 忽略/未知类型忽略、设备恢复且门空触发核对、未连接策略 reconcile 不请求 | 未覆盖完整 WSS 连接/断开/重连/后台暂停/引导超时、旧 generation 回调忽略、坏 payload 缺 doors（F15）、发布状态线程安全。 |
| `ShowerLocalDataSourceTests.swift` | 8 | 会话持久化水合、损坏清会话、已登出 JSON 视为损坏清除、登出输入清键、账密持久化水合、损坏清账密、空账密删键、缺失键发布空并置水合标记 | 未覆盖加密抛错时状态不变、重复水合幂等、并发保存。 |
| `ShowerModelsTests.swift` | 20 | 失败文案透传/回落、accountLabel 组合与单字段、双 token 登录判定、会话/账密 Pair 缺字段默认、密码校验、密码规范化（全角/过滤/截断）、水控状态已知位/授权位、开关结果文案、Envelope 必填 status/toastText 归一与解析、JsonSupport 类型读取 | `testJsonSupport_readsNumbersBooleansAndStrings` 未覆盖 2^63 上界（R14）；未覆盖未知错误类型/空 description。 |
| `ShowerPkceTests.swift` | 6 | RFC 7636 附录 B challenge 向量、verifier URL 安全与长度、state 随机性、账号中心常量、回调 URI 严格匹配、浴室接口常量 | 未覆盖 verifier 长度下界、大量随机碰撞（无必要）、URL 大小写/端口等额外异常形态（已有部分）。 |
| `ShowerRepositoryHoldTests.swift` | 9 | hold 状态 applied/pending/arming 映射、404→none、失败保持状态、未知 state/outcome 抛错、setHold POST `{}` 与返回状态、resume 三结果置 none、problem JSON 保留 detail | 未覆盖 `holdState` 发布顺序、超时/网络错误文案。 |
| `ShowerRepositoryParsingTests.swift` | 15 | 水控状态聚合/跳过缺失项、缺 data/boards 失败与空 boards 成功、非法 JSON 失败、assign 文案归一与学号 trim、失败信封文案、空 terminalMessage 返回空、problem detail、settle 路径与文案、waterOpen 空信封成功/失败文案 reason_code 回落、waterClose 路径与失败、saveCredentials 更新、live 控制委托、awaitLiveBootstrap 超时映射与完成返回 | 未覆盖 `refreshHoldStatus` 外其它接口网络异常映射、`reconcileLiveState` 委托、`beginLiveBootstrap` 顺序策略与重连调用。 |
| `ShowerSessionCommandCoordinatorTests.swift` | 22 | 分配成功后下一门换账号、帧反映后释放、失败立即释放、帧不到超时释放、超时后下一门可复用、同门重入忽略、未登录/无账密提示、全部占用、离线忽略、结算文案 trim/回落/失败文案/他人门忽略、长按缓存未知/占用/已知授权/已知覆盖、读板结果文案、失败不读板、读板失败旧状态与回退文案、水 pending 重入、分配 pending 阻长按 | 未覆盖结算成功释放后推送延迟期间的重复点击、水控命令进行中门域点击是否受限、长按缓存已知但门状态变化、取消。 |
| `ShowerSettingsViewModelTests.swift` | 18 | 初始状态、未登录草稿保留、增删改与密码规范化、重排非法索引忽略、保存过滤与 trim、保存中禁用与防重入、保存快照忽略期间编辑、保存失败复位、登录成功 URL/失败文案、登出成功/失败文案、仓库消息转发、复制账号 ID 条件、消息通道、session 变化更新状态 | 未覆盖保存抛加密错误（仅业务失败）、`browserUrls` 多次登录、凭证观察外部更新草稿不覆盖（已测初始）。 |
| `ShowerStatusCardViewModelTests.swift` | 12 | toggleHold 各 hold 状态对应 setHold/resume 与文案、problem 失败文案保持状态、刷新失败提示、动作失败网络文案、重入忽略、refresh 同时拉 hold 与引导、仓库/协调器变化映射到 uiState | 未覆盖 `refresh` 的 hold 拉取失败静默、消息总线 Toast 主线程、观察任务取消。 |
| `ShowerStatusRefreshCoordinatorTests.swift` | 6 | 健康会话仅 reconcile 不引导、reconcile 失败不标记 liveFailed、不健康引导成功清 inFlight、并发刷新合并单次引导、引导失败标记失败、ensure handler 触发刷新 | 未覆盖健康 reconcile 与网络代次变化、等待超时映射、RefreshExecutor 重试时序。 |
| `XinghuoAuthInterceptorTests.swift` | 5 | 有 token 注入 Bearer、无 token 匿名、token trim、Holder 水合超时后置位放行、ApiClient 请求注入头 | 未覆盖超时日志事件（仅等待行为）、并发 authorize。 |
| `XinghuoEnvelopeTests.swift` | 6 | requireOk 成功/服务端文案、requireData 解码、缺 data 失败、SessionFlags 按 code、宽松字段与未知键、会话 DTO snake_case 解析 | 未覆盖 requireData 解码失败归类网络、空白 msg 文案、data 为 null。 |
| `XinghuoLocalDataSourceTests.swift` | 7 | 空存储水合不写盘、加密会话与开关水合、密文损坏清凭据保留开关、保存登录加密并发布会话、清除认证保留开关、保存开关明文、密码字段空白时凭据无效 | 未覆盖部分键缺失、账号空白但密码存在、嵌套加密器抛错、`saveEnabled` 与 `saveLogin` 并发。 |
| `XinghuoRepositoryTests.swift` | 9 | 登录成功持久化与会话请求路径、业务失败服务端文案、空白 token 不持久化、HTTP 失败网络文案、ensureSessionToken 当前复用/无凭据失败/凭据重登、登出保留开关、登录前保存开关 | 缺口：**未覆盖信封 401 时真实仓库与 Provider 组合的重登行为（F1）**；未覆盖密码空白、保存登录加密失败、并发 ensureSessionToken。 |
| `XinghuoSettingsViewModelTests.swift` | 6 | 初始读取、开关持久化更新、登录成功更新会话与 loading、登录失败展示服务端文案与复位 loading、空白输入忽略、登出清表单复位会话 | 未覆盖开关保存失败（实际不抛）、登录重入、账号密码输入更新、复制 Token 行（视图逻辑）、并发登出重登。 |
| `XinghuoWasherPayTokenProviderTests.swift` | 11 | NQT/IMEI 绑定领取、信封 401 重登一次重试、未绑定自动绑定（名称/缺省名称/codeless 更新）、缺 IMEI 失败、空会话 token 失败、传输失败网络文案、源复用、拦截开关跟随设置 | 缺口：401 用例使用契约假仓库（`reloginCalls++`、`ensureSessionToken` 恒返回 fresh-token）且响应桩不校验请求 Authorization，无法暴露真实仓库返回旧 token 的 F1；未覆盖列表整体解码失败触发绑定、取消路径。 |

测试覆盖结论：

1. 纯函数与 DTO/映射层覆盖充分：登录签名、设备错误码路由、水控状态位、Door 点击决策与视觉参数、OAuth/PKCE、信封/错误文案、Store 加密落盘等均有针对性断言。
2. 组合层与并发状态机存在明显缺口：真实仓库与 Provider 的 401 重登组合（F1）、饮水 `order/list` 业务失败分支（F2）、退出后与在途刷新竞态（F3）、洗衣机协调器与支付网关并发/取消路径（F11/F14/F7）、Shower WSS 完整生命周期与部分载荷（F15）均未被现有测试覆盖。
3. 现有测试中部分用例固化了潜在缺陷行为（`ShowerAuthRepositoryTests.testRefreshSession_failureClearsSessionAndEmitsExpiredMessage` 对应 F4；`ShowerSessionCommandCoordinatorTests` 中离线未配置提示顺序与读板失败回退文案）；如后续确认修复，需同步调整对应测试预期。
4. 测试桩局限：`StubURLProtocol` 为严格顺序队列且不校验请求头/不模拟取消与延迟；Xinghuo/部分测试使用透传加密器与契约假仓库，无法发现真实密钥链实现与真实仓库组合问题。

## 六、初次自查结论与待确认事项（修复前记录）

1. 初次自查已逐一通读 `ios/Flash` 117 个源码文件并静态核对 `ios/FlashTests` 38 个文件；当时未修改任何源码或测试。
2. 未发现已确认的 P0 级崩溃/数据损坏路径；确认 5 项 P1（F1–F5）、11 项 P2（F6–F16）及若干 R 级观察项。
3. 用户随后明确要求“无论如何需要你全部修复，反复核查官方文档，然后再次循环自查，最后确保全部正常”，据此进入第二阶段修复与验证（见第七节）。
4. 验证限制：初次审查为静态审查，未执行编译、单测、真机与接口抓包；涉及服务端实际报文形态的项（F9、R9、R12、F1 真实服务端返回、F7 系统取消错误类型）仍需在实际环境验证后最终定性。

## 七、修复实施与第二轮自查

### 7.1 修复范围与决策依据

- 范围：`main` 分支的全部 iOS 源码与测试（`ios/Flash/**`、`ios/FlashTests/**`），并按用户“整个项目都修、不只某个模块”的要求同步修复 Android 端同源缺陷（`android/app/src/main/java/com/ryanliu/flash/**` 与既有测试文件）；两端最终展示行为一致，内部实现各自遵循平台推荐做法（iOS 使用 Keychain/AVFoundation/Task 取消处理器等，Android 使用 Keystore/Compose/OkHttp/Kotlin 协程等）。
- 依据等级：官方文档原文 / 项目既有惯例 / Android 源码对照 / 静态推断。已实际获取的官方依据：
  - Apple Security：`kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly`（重启后首次解锁前不可访问、ThisDeviceOnly 不迁移）与 `SecItemAdd`（Keychain 读写返回 OSStatus）。
  - Apple AVFoundation：`AVCaptureDevice.lockForConfiguration()`（修改 `focusMode` 等硬件属性前必须先成功加锁）。
  - Apple Swift：`withTaskCancellationHandler(operation:onCancel:)`（任务已取消时先执行取消处理器；处理器并发执行，持有锁时不得在锁内恢复 continuation）。
  - RFC Editor RFC 6749 §6 / §5.2（刷新令牌失败返回 §5.2 错误响应；`invalid_grant` 表示刷新令牌无效、过期、撤销、重定向 URI 不匹配或签发对象不符）。
- 其余实现遵循项目既有模式（仓库协议、Generation 代次、`ShowerAsyncMutex`、`RefreshExecutor`、现有测试支撑类）。

### 7.2 发现修复记录

| 编号 | 状态 | 修复实现 | 回归测试/验证 |
|---|---|---|---|
| F1 | 已修复 | 星火仓库协议新增 `refreshSessionToken()` 强制以已存账密重登；Provider 遇到信封 401 改调该方法；仓库内账密登录与自动重登统一走代次校验与持久化 | `XinghuoRepositoryTests.testRefreshSessionTokenIgnoresCachedTokenAndPersistsNewLogin`；`XinghuoWasherPayTokenProviderTests.testAcquireSessionExpiredRealRepositoryRelogsAndRetriesWithNewToken`（断言重试请求 Authorization 为新 token） |
| F2 | 已修复 | 饮水订单分页在 `fetchOrderListPage` 后调用 `envelope.requireSuccess()`，业务失败整次刷新失败且不写空快照 | `PenguinLifeWaterPaginationTests.testRefreshListBusinessFailureFailsAndKeepsExistingSnapshot` |
| F3 | 已修复 | 余额/饮水卡片 VM 引入会话代次与 token 快照，退出或切换账号后丢弃在途结果；饮水仓库新增会话有效才提交快照的重载；`RefreshExecutor` 支持按 scope 隔离任务，旧任务完成不会清理新任务 | `PenguinLifeWaterCardViewModelTests.testLogoutDuringRefreshDiscardsLateResult`；`RefreshExecutor` scope/token 逻辑静态复核 |
| F4 | 已修复 | 刷新令牌错误按 RFC 6749 分类为 `ShowerOAuthFailure(code,message)`；仓库仅在 `invalid_grant` 时清会话并提示过期，传输错误与其他 OAuth 错误保留会话返回 nil | `ShowerAuthRepositoryTests.testRefreshSession_failureClearsSessionAndEmitsExpiredMessage`、`testRefreshSession_transportFailureKeepsSessionWithoutExpiredMessage`、`testRefreshSession_nonInvalidGrantOAuthErrorKeepsSession`；`ShowerAuthRemoteDataSourceTests.testTokenError_fallsBackToErrorFieldWhenDescriptionMissing` |
| F5 | 已修复 | `FlashOutlinedField` 新增 `isSecure`（SecureField，保留同外观与键盘类型）；浴室密码框启用遮蔽；星火设置复用同一组件并删除重复的私有密码框 | 编译验证；样式结构人工复核 |
| F6/R1 | 已修复 | Keychain 密钥读取/首生成在静态锁内串行化并按 service+alias 缓存；`decrypt` 分离 Keychain 错误与密文认证失败；胖乖/星火/浴室本地数据源区分 `.storageUnavailable`，保留磁盘凭据仅发布空内存态；洗衣机登记表 Keychain 不可用时拒绝覆盖写盘 | `XinghuoLocalDataSourceTests.testHydrateKeychainUnavailableKeepsStoredCredentialsAndLogsOutInMemory`；`ShowerLocalDataSourceTests.testKeychainUnavailable_keepsStoredSessionAndCredentials` |
| F7 | 已修复 | 胖乖 HTTP 客户端显式捕获 `URLError.cancelled` 转为 `CancellationError`，与星火/浴室客户端一致 | 源码对照复核；取消路径依赖现有透传 |
| F8 | 已修复 | 扫码相机焦点配置先检查 `isFocusModeSupported(.continuousAutoFocus)`，`do/catch` 包裹 `lockForConfiguration()` 并以 `defer` 解锁，失败记录日志；手电配置失败同样记录日志 | 官方文档核对；编译验证 |
| F9 | 已修复 | `JSONValue.number` 改为 `Decimal`，解码优先 Decimal，`primitiveContent` 与订单列表/会话标量统一经 `NSDecimalNumber` 输出十进制文本；`markMinutes` 同步适配 | `PenguinLifeWaterPaginationTests.testJSONValuePreservesLargeIntegerPrecision` |
| F10 | 已修复 | 饮水仓库 `ordersSnapshot` 以 `NSLock` 保护读写、替换、清空与重置 | 并发访问静态复核；饮水分页测试全量运行 |
| F11 | 已修复 | 洗衣机协调器：支付在途时 `start` 不重置状态；加载流程增加取消检查；`pay` 直接使用传入会话，去掉旧 `currentSelectingSession` 回读；`PricingFailure` 增加 `isAuthFailure`，仅截取会话登录失效才作废 token 重领 | 协调器相关测试与编译验证；静态复核 `retry/pay/ensurePayMethod` 路径 |
| F12 | 已修复 | 运行订单登记改为同订单号原位替换，与扫码登记语义一致；两登记表补充 Keychain 不可用保护 | 静态复核；现有洗衣机测试 |
| F13 | 已修复 | 登记订单详情 `orderStatus == nil` 时保留登记并记录日志；仅明确非运行态或业务判定失效才移除 | 静态复核 |
| F14 | 已修复 | 支付宝网关改用 `withTaskCancellationHandler` + 锁保护 pending/active/cancelled 集合；取消、新请求替换、旧回调按支付 ID 过滤，continuation 均在锁外恢复 | 官方文档核对；静态复核；解析函数保留既有行为 |
| F15 | 已修复 | `parseDoorUpdate` 改为可选返回：缺失 payload/doors 返回 nil 并忽略消息，显式空数组仍清空；引导超时清理连接后发布 `isSocketConnected=false` 且保留快照字段 | `ShowerLiveTests.testParseDoorUpdate_parsesFieldsSortsAndDropsMissingDoorNo`、`testHandleMessage_doorUpdatePublishesDoorsAndCalibratesClock` |
| F16/R13 | 已修复 | 浴室授权流程新增授权代次，回跳完成在提交互斥锁内校验代次，登出/新授权使旧任务失效并撤销新令牌；星火登录/重登以 `ShowerAsyncMutex` 串行化，代次在读取凭据前捕获，登出或新登录使旧提交失效；`ShowerAsyncMutex` 支持等待取消 | `XinghuoRepositoryTests` 新增重登与 HTTP 401 用例；`ShowerAuthRepositoryTests` 新增刷新分类用例；编译验证 |
| F17 | 已修复 | 喷头进度环增加按钮 traits、默认点击 accessibilityAction 与命名“水控开关”长按动作，受 `clickEnabled` 保护 | 静态复核 |
| F18/R14 | 已修复 | `ShowerJsonSupport.int` 改用 `Int(exactly:)`，消除 2^63 转换陷阱 | `ShowerModelsTests.testJsonSupportInt_rejectsOverflowAndFraction` |
| F19 | 已修复 | 日志轮转归档名同秒冲突追加序号；归档清理排除活动文件 `flash.log` 并要求 `.log` 扩展名 | 静态复核 |
| F20 | 已修复 | 停水失败文案改用业务错误原文或“结算失败”；`awaitMsgSyncAck` 后检查取消；积分风控与店铺轮廓解析透传 `CancellationError`；洗衣机门店轮廓解析同样透传取消 | 现有出水控制器测试与编译验证 |
| R2 | 已修复 | 网络恢复事件改为对每个在恢复后新注册的订阅者补发最近一次恢复，与 Android `SharedFlow(replay=1)` 语义对齐 | 静态复核 |
| R3 | 已修复 | `RefreshExecutor` 增加 scope 隔离与任务代次；取消错误不再被判定为瞬态重试；单次尝试改为业务块/网络代次/取消竞速，代次变化或取消时立即返回并取消业务任务，不再等待不响应取消的块；业务成功时即使 epoch 变化也不再重跑，避免重复刷新 | 静态复核；既有刷新相关单测通过 |
| R4 | 已修复 | `ShowerStatusCardViewModel` 新增 `refreshAwait()` 等待实时状态与延长服务刷新；首页下拉刷新等待四卡完成 | 编译验证；现有 Shower VM 测试 |
| R5/R6/R7 | 已修复 | 胖乖设置 VM 入口防重入并在入口同步置位 loading，结束 `defer` 复位；发送验证码按钮受 `isSendingCode` 禁用；退出/清本地取消冷却任务；验证码登录成功清空 `verifyInput` | 编译验证；静态复核 |
| R8 | 已修复 | 手机号/验证码过滤改为仅 ASCII 数字 0–9 | 静态复核 |
| R9 | 已修复 | SKU/附加商品判断改为非空 `attach != 0`；价格优先去空白后的优惠价、原价，均缺失保留“¥”占位 | 静态复核 |
| R10 | 已修复 | `continueImmediate` 分支在控制器中增加 300 ms 退避，避免 null 快照紧循环；判据纯函数与测试保持不变 | `PenguinLifeWaterPollTests` 现有判据用例 |
| R11 | 已修复 | 浴室实时状态存储改用 `NSRecursiveLock`，消除同线程重入死锁 | 静态复核 |
| R12 | 已修复 | 星火设备清单逐条解码跳过坏条目；HTTP 401 映射为 `XinghuoEnvelope(code: 401)` 并保留服务端文案（缺省“登录已失效”） | `XinghuoRepositoryTests.testHttpUnauthorizedMapsToUnauthorizedEnvelopeMessage` |

### 7.3 第二轮自查结论

1. 全量检索受影响协议/类型使用点：`XinghuoRepository` 全部 conformer（真实实现与两处测试假仓库）均补齐 `refreshSessionToken()`；`PenguinLifeWaterRepository` 所有实现与测试替身兼容新重载默认实现；`ShowerAuthRemoteDataSource` 刷新错误类型变更同步更新测试预期。
2. 全量检索被修改 API 的调用点：`FlashOutlinedField` 新增参数具备默认值，现有调用保持兼容；`ShowerAsyncMutex.withLock` 改为 throws 后全部调用方（浴室认证仓库、刷新协调器、星火仓库）均已显式处理；`parseDoorUpdate` 可选返回值仅影响消息处理与测试。
3. 测试弱化检查：未删除或跳过任何既有断言；仅对 F4 错误类型变化同步更新 `ShowerAuthRemoteDataSourceTests` 断言类型并保留消息断言，另新增覆盖用例。
4. 残余风险：服务端实际报文形态相关项（F9、R9、R12、F1 真实服务端返回、F7 系统取消错误类型）需真实环境抓包确认；Android 同源缺陷已同步修复并完成本机 Gradle 测试与静态检查（见 7.5）。

### 7.4 CI 与验证记录

- 首轮修复提交 `df3e330`（`fix(ios): 修复代码自查发现的逻辑与并发问题`）：GitHub Actions `iOS` 运行 `50522844244`，`build`（Build for testing + Run unit tests）与 `unsigned-ipa` 均成功。
- 后续提交 `d64fdf2` 经同一工作流验证：运行 `50524444107`，`build` 与 `unsigned-ipa` 均成功，未签名 IPA 已对应 `d64fdf2`。
- Android 端同源缺陷修复后在 Windows 本机执行 `android/gradlew.bat` 的 `:app:testDebugUnitTest`、`:app:ktlintCheck`、`:app:detekt`、`:app:lintDebug`，全部通过；未执行 Android 仪器化/真机测试。
- 提交 `4b161a3` 触发 GitHub Actions iOS 运行 `50527694480`：`build` 与 `unsigned-ipa` 均成功，未签名 IPA 已更新（1,846,575 字节，资产更新时间 2026-12-19 19:10:50 UTC）。
- 本次记录更新随 `main` 合并提交推送，提交命中 `.github/workflows/ios.yml` 的 `ios/**` 触发路径；发布改为 `main` 基线与不可变版本标签 `ios-v2.0.0+7`（annotated tag）的正式 Release，旧预发布页与轻量标签已清除，最终运行编号与结果以交付说明为准。

### 7.5 Android 端同源缺陷修复与验证

| 对应项 | Android 修复实现 | 验证 |
|---|---|---|
| F1 | `XinghuoRepository` 新增 `refreshSessionToken()`；`XinghuoRepositoryImpl` 以 `Mutex` + 登录代次串行化登录/重登/登出，重登前捕获代次并在落盘前后校验，落盘期间登出则清理迟到会话；`XinghuoWasherPayTokenProvider` 401 分支改为强制刷新令牌 | `XinghuoRepositoryTest.refreshSessionToken_forcesReloginWithStoredCredentials`、`XinghuoWasherPayTokenProviderTest.acquire_sessionExpired_relogsOnceAndRetries` |
| F2 | `PenguinLifeWaterRepository` 订单分页在 `fetchOrderListPage` 后调用 `envelope.requireSuccess()` | 现有 `PenguinLifeWaterPaginationTest` 全量通过 |
| F3 | 余额/饮水卡片 ViewModel 引入会话代次与 token 快照并校验过期结果；饮水仓库 `refreshWaterOrders(isCurrent)` 提交前校验会话；`RefreshExecutor.run` 增加 scope 隔离；饮水 VM 登出清理快照 | `RefreshExecutorTest` 新增 scope 隔离用例，现有 VM 测试通过 |
| F4 | 浴室认证远端新增 `ShowerOAuthFailure` 分类；仓库仅在 `invalid_grant` 时清会话并提示，传输失败与其他 OAuth 错误保留会话 | `ShowerAuthRepositoryImplTest.refreshSession_transportFailureKeepsSession`、现有 `invalid_grant` 用例 |
| F11 | 洗衣机协调器 `start` 在支付在途时直接返回；加载流程补 `ensureActive()`；`pay` 直接使用传入会话；`PricingFailure` 增加 `isAuthFailure` 且仅 `NotLoggedIn` 触发重领；`toggleAttach` 改为空安全判断 | 现有协调器相关单测通过，`:app:detekt` / `:app:lintDebug` 通过 |
| F12 | `PenguinLifeWasherRunningOrderStore.register` 改为同订单号原位替换 | `PenguinLifeWasherRunningOrderStoreTest.register_sameOrderUpdatesInPlace` |
| F13 | `PenguinLifeWasherCardViewModel` 登记订单刷新在 `orderStatus == null` 时保留登记并记录日志，仅明确非运行态/业务判定失效时移除 | 现有卡片 ViewModel 测试通过 |
| F15 | `ShowerLiveMapping.parseDoorUpdate` 改为可空返回（缺失 doors 返回 null，显式空数组返回空列表）；`ShowerLiveDataSource` 忽略缺失载荷消息并记录日志；引导超时后发布 `isSocketConnected=false` 并保留快照 | `ShowerDoorPresentationTest.liveMapping_doorUpdateWithoutDoorsIsIgnored`、既有 Live 解析测试 |
| F16/R13 | 浴室授权仓库新增授权代次并在提交互斥锁内校验，登出/新授权使旧流程失效并撤销令牌；星火自动重登统一走登录锁与代次；Android `Mutex` 原生支持取消 | 现有浴室认证与星火测试通过 |
| F20/R10 | `PenguinLifeDispenseController` 停水失败改用业务原文或“结算失败”；`awaitMsgSyncAck` 后补取消检查；轮询取消透传；`ContinueImmediate` 增加 300 ms 退避；后付静默准备、积分风控、店铺轮廓解析透传取消 | 现有出水控制器/后付测试通过 |
| R5–R8 | 胖乖设置 VM 发送验证码、登录、Token 导入入口同步防重入并在 `finally` 复位；发送按钮受 `isSendingCode` 禁用；退出登录与仅清本地均取消冷却任务；登录成功清空 `verifyInput`；手机号/验证码仅保留 ASCII 数字 | 编译与静态检查通过 |
| R9 | 洗衣机页面 `selectedSku?.attach` 空安全判断；价格为空白串时回退原价，均缺失保留“¥”占位 | 编译与 lint 通过 |
| R12 | 星火设备清单逐条容错解码并记录坏条目日志；HTTP 401 映射 `XinghuoEnvelope(code=401)` 并保留服务端文案 | `XinghuoWasherPayTokenProviderTest.acquire_malformedListItem_skipsBadEntryAndFindsTarget` |
| 验证 | 本机 Android 工具链：`.\gradlew.bat :app:testDebugUnitTest :app:ktlintCheck :app:detekt :app:lintDebug --console=plain --offline` 全部 `BUILD SUCCESSFUL`；未弱化、跳过或删除任何既有测试断言 | 命令实际输出见交付记录 |