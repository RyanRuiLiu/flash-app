package com.ryanliu.flash.shower.data

/**
 * 实时喷头门状态（WSS 项）。
 *
 * @property doorNo 喷头编号。
 * @property state 状态值（如 free / waiting / bathing）。
 * @property certno 学号；空串表示无人。
 * @property bathTime 累计洗浴时长（秒）。
 * @property openTime 分配时间戳（秒）；0 未分配。
 * @property inTime 开阀时间戳（秒）。
 * @property closeTime 关阀时间戳（秒）。
 */
data class ShowerDoor(
    val doorNo: Int,
    val state: String,
    val certno: String = "",
    val bathTime: Int = 0,
    val openTime: Long = 0L,
    val inTime: Long = 0L,
    val closeTime: Long = 0L,
)
