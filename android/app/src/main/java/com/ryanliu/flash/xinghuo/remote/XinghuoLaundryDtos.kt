package com.ryanliu.flash.xinghuo.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** `machine/list` 条目：星火侧常用设备（`machine_id` 与胖乖 goodsId 同一 id 空间）。 */
@Serializable
data class XinghuoMachineItemDto(
    val id: Long,
    @SerialName("machine_id") val machineId: String = "",
    @SerialName("shop_id") val shopId: String = "",
    @SerialName("code_type") val codeType: String = "",
)

/** `machine/list` 成功信封 `data`。 */
@Serializable
data class XinghuoMachineListDto(
    val list: List<XinghuoMachineItemDto> = emptyList(),
)

/** `machine/select` 请求体：唤醒星火侧绑定的常用设备。 */
@Serializable
data class XinghuoMachineSelectRequest(
    val id: Long,
)

/** `machine/select` / `order/scan-qr` 会话对象（截取链路持 `token` 与 `shop_id`）。 */
@Serializable
data class XinghuoMachineSessionDto(
    @SerialName("machine_id") val machineId: String = "",
    val category: String? = null,
    @SerialName("shop_id") val shopId: String = "",
    val token: String = "",
    @SerialName("qr_upload_id") val qrUploadId: Long = 0,
)
