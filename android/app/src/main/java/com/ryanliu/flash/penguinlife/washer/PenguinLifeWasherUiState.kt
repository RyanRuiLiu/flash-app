package com.ryanliu.flash.penguinlife.washer

import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherAttachItem
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherDevice
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherPreview
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherSession
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherSessionCopy
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherSessionState
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherSku

/** 选程序页的展示相位。 */
internal enum class PenguinLifeWasherPhase {
    Loading,
    Selecting,
    CheckingDevice,
    CreatingOrder,
    Paying,
    PollingPayStatus,
    Starting,
    LoadingOrderDetail,
    Running,
    Completed,
    Failed,
}

/** 选程序页用户操作。 */
internal sealed interface PenguinLifeWasherAction {
    data class SelectSku(
        val skuId: String,
    ) : PenguinLifeWasherAction

    data class ToggleAttach(
        val attachSkuId: String,
    ) : PenguinLifeWasherAction

    data object Confirm : PenguinLifeWasherAction

    /** 比价失败后仅重新测价，不建单。 */
    data object RetryPrice : PenguinLifeWasherAction
}

/** 选程序页 UI 状态；Activity 永远不进入 ViewModel。 */
internal data class PenguinLifeWasherUiState(
    val phase: PenguinLifeWasherPhase = PenguinLifeWasherPhase.Loading,
    val goodsId: String = "",
    val deviceName: String = "",
    val device: PenguinLifeWasherDevice? = null,
    val skus: List<PenguinLifeWasherSku> = emptyList(),
    val attachItems: List<PenguinLifeWasherAttachItem> = emptyList(),
    val selectedSkuId: String? = null,
    val selectedAttachSkuIds: Set<String> = emptySet(),
    val preview: PenguinLifeWasherPreview? = null,
    val estimatedPrice: String? = null,
    val priceLoading: Boolean = false,
    /** 多账号比价进行中：按钮显示进度与当前最低价。 */
    val compareRunning: Boolean = false,
    val compareIndex: Int = 0,
    val compareTotal: Int = 0,
    /** 比价全部失败且无价格：按钮提示重新获取价格。 */
    val priceFailed: Boolean = false,
    /** 已建单未支付：按钮动作是继续支付。 */
    val hasPendingOrder: Boolean = false,
    /** 点击后、进入前台忙态前的提交文案。 */
    val submittingLabel: String? = null,
    val errorMessage: String? = null,
    val busyLabel: String? = null,
    val canSubmit: Boolean = false,
    /** 设备维护公告（服务端下发，空串不展示）。 */
    val announcement: String = "",
)

/** 底部主按钮的文案/可用态/动作/加载态。 */
internal data class PenguinLifeWasherPrimaryAction(
    val label: String?,
    val enabled: Boolean,
    val action: PenguinLifeWasherAction?,
    val loading: Boolean = false,
)

private val NON_BUSY_PHASES =
    setOf(
        PenguinLifeWasherPhase.Selecting,
        PenguinLifeWasherPhase.Failed,
        PenguinLifeWasherPhase.Loading,
    )

/** 底部主按钮唯一推导；Screen 只消费，不再重复推导文案。失败不提供重试按钮。 */
@Suppress("LongMethod", "CyclomaticComplexMethod")
internal fun penguinLifeWasherPrimaryAction(
    uiState: PenguinLifeWasherUiState,
): PenguinLifeWasherPrimaryAction {
    val isBusy = uiState.phase !in NON_BUSY_PHASES
    return when {
        uiState.phase == PenguinLifeWasherPhase.Loading ||
            uiState.phase == PenguinLifeWasherPhase.Running ||
            uiState.phase == PenguinLifeWasherPhase.Completed ||
            uiState.phase == PenguinLifeWasherPhase.Failed
        -> {
            PenguinLifeWasherPrimaryAction(label = null, enabled = false, action = null)
        }

        isBusy -> {
            PenguinLifeWasherPrimaryAction(
                label = uiState.busyLabel ?: "处理中…",
                enabled = false,
                action = null,
            )
        }

        uiState.submittingLabel != null -> {
            PenguinLifeWasherPrimaryAction(
                label = uiState.submittingLabel,
                enabled = false,
                action = null,
            )
        }

        else -> {
            val comparePrice = uiState.preview?.realPrice
            when {
                uiState.compareRunning -> {
                    val price = comparePrice ?: uiState.estimatedPrice
                    PenguinLifeWasherPrimaryAction(
                        label =
                            price?.let { text ->
                                "比价中（${uiState.compareIndex}/${uiState.compareTotal}）· ¥$text"
                            } ?: "比价中（${uiState.compareIndex}/${uiState.compareTotal}）",
                        enabled = uiState.canSubmit,
                        action = PenguinLifeWasherAction.Confirm,
                    )
                }

                uiState.priceFailed && comparePrice == null -> {
                    PenguinLifeWasherPrimaryAction(
                        label = "重新获取价格",
                        enabled = uiState.canSubmit,
                        action = PenguinLifeWasherAction.RetryPrice,
                    )
                }

                else -> {
                    // 服务端净价优先，本地估算即时占位（测算中随转圈提示）。
                    val price = comparePrice ?: uiState.estimatedPrice
                    val label =
                        when {
                            uiState.hasPendingOrder && price != null -> "继续支付 · ¥$price"
                            uiState.hasPendingOrder -> "继续支付"
                            price != null -> "确认下单 · ¥$price"
                            else -> "确认下单"
                        }
                    PenguinLifeWasherPrimaryAction(
                        label = label,
                        enabled = uiState.canSubmit,
                        action = PenguinLifeWasherAction.Confirm,
                        loading = uiState.priceLoading,
                    )
                }
            }
        }
    }
}

/** 将状态机状态映射为页面状态；不在 Composable 内做业务推导。 */
@Suppress("LongMethod", "CyclomaticComplexMethod")
internal fun PenguinLifeWasherSessionState.toWasherUiState(): PenguinLifeWasherUiState =
    when (this) {
        PenguinLifeWasherSessionState.Idle -> {
            PenguinLifeWasherUiState()
        }

        is PenguinLifeWasherSessionState.LoadingDevice -> {
            PenguinLifeWasherUiState(
                goodsId = goodsId,
                deviceName = deviceName,
            )
        }

        is PenguinLifeWasherSessionState.SelectingSku -> {
            PenguinLifeWasherUiState(
                phase = PenguinLifeWasherPhase.Selecting,
                goodsId = session.goodsId,
                deviceName = session.deviceName,
                device = session.device,
                skus = session.skus,
                attachItems = session.attachItems,
                selectedSkuId = session.selectedSkuId,
                selectedAttachSkuIds = session.selectedAttachSkuIds,
                preview = session.preview,
                estimatedPrice = session.estimatedPrice,
                priceLoading = priceLoading,
                compareRunning = compareRunning,
                compareIndex = compareIndex,
                compareTotal = compareTotal,
                priceFailed = priceFailed,
                hasPendingOrder = session.createdOrder != null,
                submittingLabel = submittingLabel,
                errorMessage = errorMessage,
                canSubmit = session.selectedSkuId != null,
                announcement =
                    session.device.announcementContent
                        .orEmpty()
                        .trim(),
            )
        }

        is PenguinLifeWasherSessionState.CheckingDevice -> {
            baseBusy(session, PenguinLifeWasherPhase.CheckingDevice, "检查设备中…")
        }

        is PenguinLifeWasherSessionState.CheckingLocation -> {
            baseBusy(session, PenguinLifeWasherPhase.CheckingDevice, "检查定位要求中…")
        }

        is PenguinLifeWasherSessionState.CreatingOrder -> {
            baseBusy(session, PenguinLifeWasherPhase.CreatingOrder, "创建订单中…")
        }

        is PenguinLifeWasherSessionState.Paying -> {
            baseBusy(session, PenguinLifeWasherPhase.Paying, "等待支付结果…")
        }

        is PenguinLifeWasherSessionState.PayingBalance -> {
            baseBusy(session, PenguinLifeWasherPhase.Paying, "余额支付中…")
        }

        is PenguinLifeWasherSessionState.PollingPayStatus -> {
            baseBusy(session, PenguinLifeWasherPhase.PollingPayStatus, "确认支付结果…")
        }

        is PenguinLifeWasherSessionState.Starting -> {
            baseBusy(session, PenguinLifeWasherPhase.Starting, "启动设备中…")
        }

        is PenguinLifeWasherSessionState.LoadingOrderDetail -> {
            baseBusy(session, PenguinLifeWasherPhase.LoadingOrderDetail, "加载订单状态…")
        }

        is PenguinLifeWasherSessionState.Running -> {
            PenguinLifeWasherUiState(
                phase = PenguinLifeWasherPhase.Running,
                goodsId = session.goodsId,
                deviceName = session.deviceName,
                device = session.device,
                skus = session.skus,
                attachItems = session.attachItems,
                selectedSkuId = session.selectedSkuId,
                selectedAttachSkuIds = session.selectedAttachSkuIds,
                estimatedPrice = session.estimatedPrice,
            )
        }

        is PenguinLifeWasherSessionState.Completed -> {
            PenguinLifeWasherUiState(
                phase = PenguinLifeWasherPhase.Completed,
                goodsId = session.goodsId,
                deviceName = session.deviceName,
                device = session.device,
                skus = session.skus,
                attachItems = session.attachItems,
            )
        }

        is PenguinLifeWasherSessionState.Failed -> {
            PenguinLifeWasherUiState(
                phase = PenguinLifeWasherPhase.Failed,
                goodsId = session?.goodsId.orEmpty(),
                deviceName = session?.deviceName.orEmpty(),
                device = session?.device,
                skus = session?.skus.orEmpty(),
                attachItems = session?.attachItems.orEmpty(),
                selectedSkuId = session?.selectedSkuId,
                selectedAttachSkuIds = session?.selectedAttachSkuIds.orEmpty(),
                estimatedPrice = session?.estimatedPrice,
                // 有设备内容（表单可见）的失败走 Toast 反馈；仅整页无内容时在页面显示。
                errorMessage = if (session?.device == null) message else null,
            )
        }
    }

/** 状态机 message → 一次性操作反馈（Toast 通道）；页面级失败（无设备内容）返回 null。 */
internal fun PenguinLifeWasherSessionState.penguinLifeWasherFeedback(): String? =
    when (this) {
        is PenguinLifeWasherSessionState.SelectingSku -> {
            errorMessage
        }

        is PenguinLifeWasherSessionState.Failed -> {
            null
        }

        is PenguinLifeWasherSessionState.Running -> {
            message ?: PenguinLifeWasherSessionCopy.WASHER_STARTED
        }

        is PenguinLifeWasherSessionState.Completed -> {
            PenguinLifeWasherSessionCopy.WASHER_DONE
        }

        else -> {
            null
        }
    }

private fun baseBusy(
    session: PenguinLifeWasherSession,
    phase: PenguinLifeWasherPhase,
    busyLabel: String,
): PenguinLifeWasherUiState =
    PenguinLifeWasherUiState(
        phase = phase,
        goodsId = session.goodsId,
        deviceName = session.deviceName,
        device = session.device,
        skus = session.skus,
        attachItems = session.attachItems,
        selectedSkuId = session.selectedSkuId,
        selectedAttachSkuIds = session.selectedAttachSkuIds,
        estimatedPrice = session.estimatedPrice,
        busyLabel = busyLabel,
    )
