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
    Previewing,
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

    data object RetryPay : PenguinLifeWasherAction

    data object CancelUnpaid : PenguinLifeWasherAction

    data object Reload : PenguinLifeWasherAction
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
    val isPreviewing: Boolean = false,
    val errorMessage: String? = null,
    val busyLabel: String? = null,
    val canSubmit: Boolean = false,
    val canRetryPay: Boolean = false,
)

/** 底部主按钮的文案/可用态/动作。 */
internal data class PenguinLifeWasherPrimaryAction(
    val label: String?,
    val enabled: Boolean,
    val action: PenguinLifeWasherAction?,
)

private val NON_BUSY_PHASES =
    setOf(
        PenguinLifeWasherPhase.Selecting,
        PenguinLifeWasherPhase.Failed,
        PenguinLifeWasherPhase.Loading,
    )

/** 底部主按钮唯一推导；Screen 只消费，不再重复推导文案。 */
internal fun penguinLifeWasherPrimaryAction(
    uiState: PenguinLifeWasherUiState,
): PenguinLifeWasherPrimaryAction {
    val isBusy = uiState.phase !in NON_BUSY_PHASES
    return when {
        uiState.phase == PenguinLifeWasherPhase.Loading ||
            uiState.phase == PenguinLifeWasherPhase.Running ||
            uiState.phase == PenguinLifeWasherPhase.Completed
        -> {
            PenguinLifeWasherPrimaryAction(label = null, enabled = false, action = null)
        }

        isBusy -> {
            PenguinLifeWasherPrimaryAction(
                label = uiState.busyLabel ?: "处理中",
                enabled = false,
                action = null,
            )
        }

        uiState.canRetryPay -> {
            PenguinLifeWasherPrimaryAction("继续支付", true, PenguinLifeWasherAction.RetryPay)
        }

        uiState.phase == PenguinLifeWasherPhase.Failed -> {
            PenguinLifeWasherPrimaryAction("重试", true, PenguinLifeWasherAction.Reload)
        }

        uiState.estimatedPrice != null -> {
            PenguinLifeWasherPrimaryAction(
                label = "确认下单 · ¥${uiState.estimatedPrice}",
                enabled = uiState.canSubmit,
                action = PenguinLifeWasherAction.Confirm,
            )
        }

        else -> {
            PenguinLifeWasherPrimaryAction(
                label = "确认下单",
                enabled = uiState.canSubmit,
                action = PenguinLifeWasherAction.Confirm,
            )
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
                isPreviewing = isPreviewing,
                errorMessage = errorMessage,
                canSubmit = session.selectedSkuId != null,
            )
        }

        is PenguinLifeWasherSessionState.Previewing -> {
            baseBusy(session, PenguinLifeWasherPhase.Previewing, "获取价格中…")
        }

        is PenguinLifeWasherSessionState.SelectingPayChannel -> {
            baseBusy(session, PenguinLifeWasherPhase.Previewing, "获取支付渠道中…")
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
                canRetryPay = canRetryPay,
            )
        }
    }

/** 状态机 message → 一次性操作反馈（Toast 通道）；页面级失败（无设备内容）返回 null。 */
internal fun PenguinLifeWasherSessionState.penguinLifeWasherFeedback(): String? =
    when (this) {
        is PenguinLifeWasherSessionState.Failed -> {
            if (session?.device == null) null else message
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
