package com.ryanliu.flash.shower.data

/**
 * 水控板状态字节的位义判断（唯一出处）。
 *
 * 位义：`0x01` 授权位、`0x02` 按钮位、`0x04` 出水位；正常状态只有
 * `0x00/0x01/0x02/0x03/0x07`，`0x04–0x06` 现场未出现，高位 `0x08–0x80` 未定义。
 * 不把位名拼成状态，也不把水控板状态解释成会话状态。
 */
private const val STATUS_LOW_MASK = 0x07
private const val AUTHORIZED_BIT = 0x01

/** 授权位与按钮位同时置位：现场需先关按钮再按电磁阀才出水。 */
private const val STATUS_WAIT_RESET = 0x03

/** 仅按钮位置位：现场按一次电磁阀即回到已关闭。 */
private const val STATUS_BUTTON_ONLY = 0x02

/** 是否为已知的合法状态字节：低位掩码内、无未定义高位。 */
internal fun isKnownWaterStatus(status: Int?): Boolean {
    if (status == null) {
        return false
    }
    return (status and STATUS_LOW_MASK.inv()) == 0
}

/** 授权位是否已置（仅合法状态字节可信；未读取与未定义位一律视为未授权）。 */
internal fun isWaterAuthorized(status: Int?): Boolean {
    val known = status?.takeIf { value -> (value and STATUS_LOW_MASK.inv()) == 0 } ?: return false
    return (known and AUTHORIZED_BIT) != 0
}

/**
 * 授权/断水操作成功后，按设备回读的状态挑结果文案。
 *
 * 状态读不出（未读取/未定义位）时按「操作已受理」给基础文案。
 */
internal fun waterActionResultText(
    action: ShowerWaterAction,
    status: Int?,
): String {
    val low =
        status
            ?.takeIf { value -> (value and STATUS_LOW_MASK.inv()) == 0 }
            ?.let { value -> value and STATUS_LOW_MASK }
    return when (action) {
        ShowerWaterAction.OPEN -> {
            if (low == STATUS_WAIT_RESET) {
                "已授权出水；电磁阀按钮已开，需按两次电磁阀才出水"
            } else {
                "已授权出水；现场按下电磁阀才出水"
            }
        }

        ShowerWaterAction.CLOSE -> {
            if (low == STATUS_BUTTON_ONLY) {
                "已断水；电磁阀按钮仍开，现场再按一次才回到已关闭"
            } else {
                "已断水"
            }
        }
    }
}

/** 水控操作方向。 */
internal enum class ShowerWaterAction {
    OPEN,
    CLOSE,
}
