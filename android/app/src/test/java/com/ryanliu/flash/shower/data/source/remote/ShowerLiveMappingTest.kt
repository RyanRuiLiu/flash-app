package com.ryanliu.flash.shower.data.source.remote

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** WSS 时钟校准回归测试：payload.at 解析与钟偏方向。 */
internal class ShowerLiveMappingTest {
    @Test
    fun calibrateClockSkew_clientMinusServer() {
        val message =
            buildJsonObject {
                put("payload", buildJsonObject { put("at", "2026-11-21T08:00:00Z") })
            }
        // 客户端 08:00:05，服务端 08:00:00：钟偏 5 秒。
        val epoch =
            java.time.Instant
                .parse("2026-11-21T08:00:00Z")
                .epochSecond
                .toDouble()
        assertEquals(
            5.0,
            ShowerLiveMapping.calibrateClockSkew(message, epoch + 5.0)!!,
            0.000001,
        )
        assertEquals(
            -3.0,
            ShowerLiveMapping.calibrateClockSkew(message, epoch - 3.0)!!,
            0.000001,
        )
    }

    @Test
    fun calibrateClockSkew_missingOrBadAtReturnsNull() {
        assertNull(ShowerLiveMapping.calibrateClockSkew(buildJsonObject { }, 0.0))
        assertNull(
            ShowerLiveMapping.calibrateClockSkew(
                buildJsonObject { put("payload", buildJsonObject { put("at", "not-a-time") }) },
                0.0,
            ),
        )
    }
}
