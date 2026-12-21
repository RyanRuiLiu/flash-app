package com.ryanliu.flash.shower.data.source.remote

/**
 * ntu-shower 服务端常量。
 *
 * ## 固定设备
 *
 * 本模块只服务 [DEVICE_ID] 这一台终端。HTTP 路径中的设备段与 WSS 的 `device_id`
 * 查询参数均由此拼接，更换设备只需修改该常量，不设设备选择器。
 */
internal object ShowerApiConfig {
    /** 服务端根地址，须以 `/` 结尾。 */
    const val HTTPS_BASE = "https://ntu-shower.ryanliu.cn/"

    /** 固定绑定的设备。 */
    const val DEVICE_ID = "1c94310a536777d6"

    const val PATH_ASSIGN = "api/v1/devices/$DEVICE_ID/assign"
    const val PATH_SETTLE = "api/v1/devices/$DEVICE_ID/settle"
    const val PATH_RELEASE = "api/v1/devices/$DEVICE_ID/release"

    /** 水控板直控：授权出水 / 断水 / 读板配置与状态。 */
    const val PATH_WATER_OPEN = "api/v1/devices/$DEVICE_ID/water/open"
    const val PATH_WATER_CLOSE = "api/v1/devices/$DEVICE_ID/water/close"
    const val PATH_WATER_STATUS = "api/v1/devices/$DEVICE_ID/water"

    /** 设备精简清单，用于判定设备是否在线。 */
    const val PATH_DEVICES = "api/v1/devices"

    /** 延长服务（hold）：登记/查询今晚延长服务意图与恢复常规电源计划。 */
    const val PATH_HOLD = "api/v1/devices/$DEVICE_ID/hold"
    const val PATH_HOLD_RESUME = "api/v1/devices/$DEVICE_ID/resume"

    /**
     * 喷头现态列表。
     *
     * `/stream` 仅推送增量，连接建立后不发送初始状态，故每次 socket 打开时须取一次全量。
     */
    const val PATH_DOORS = "api/v1/doors?device_id=$DEVICE_ID"

    /**
     * 实时推送通道。客户端不得向该连接发送任何帧：服务端据此探测断连，收到一帧即结束会话。
     * 协议层 pong 由 OkHttp 的 pingInterval 自动应答。
     */
    const val WSS_URL = "wss://ntu-shower.ryanliu.cn/api/v1/stream?device_id=$DEVICE_ID"

    /** 命令 HTTP（assign/settle/release）超时（秒）。 */
    const val COMMAND_TIMEOUT_SECONDS = 30L

    /** 主页 WSS bootstrap、下拉刷新与连接超时上限（秒）。 */
    const val BOOTSTRAP_TIMEOUT_SECONDS = 10L

    /** 主页 WSS bootstrap 等待上限（毫秒）。 */
    const val BOOTSTRAP_TIMEOUT_MS = BOOTSTRAP_TIMEOUT_SECONDS * 1_000L

    /** OkHttp 协议层 ping 间隔（秒）。 */
    const val WSS_PING_INTERVAL_SECONDS = 30L

    /** 业务接口的 HTTP Bearer 认证（Ryan Liu 账号中心访问令牌）。 */
    const val HEADER_AUTHORIZATION = "Authorization"
    const val AUTH_BEARER_PREFIX = "Bearer "
    const val HEADER_CONTENT_TYPE = "Content-Type"
    const val HEADER_ACCEPT = "Accept"
    const val CONTENT_TYPE_JSON = "application/json; charset=utf-8"

    const val FIELD_DOOR_NO = "door_no"
    const val FIELD_CERT_NO = "cert_no"
    const val FIELD_PASSWORD = "password"

    /** 命令结果的成功取值。 */
    const val STATUS_OK = "ok"

    /** 无响应体可解析时的失败 Toast 文案。 */
    const val NETWORK_FAILURE_MESSAGE = "网络异常，请稍后重试"
}
