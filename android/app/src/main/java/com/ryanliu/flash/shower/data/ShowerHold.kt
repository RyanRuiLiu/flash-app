package com.ryanliu.flash.shower.data

/**
 * 今晚延长服务的派生状态。
 *
 * 服务端只下发 pending（已登记未施加）/ arming（布防已写入待拨钟）/ applied（已施加）；
 * [NONE] 是本机对 404（未在延长中）的映射。
 */
enum class ShowerHoldState {
    NONE,
    PENDING,
    ARMING,
    APPLIED,
}

/** `POST /resume` 的成功结果；失败由 problem+json 走 Result.failure。 */
enum class ShowerResumeOutcome {
    RESUMED,
    CANCELLED,
    NOT_HOLDING,
}
