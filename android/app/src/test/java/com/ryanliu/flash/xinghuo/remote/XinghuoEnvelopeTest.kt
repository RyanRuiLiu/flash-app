package com.ryanliu.flash.xinghuo.remote

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.serializer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 星火信封解析回归测试：requireOk 文案、requireData 解码与缺载荷失败。 */
internal class XinghuoEnvelopeTest {
    @Test
    fun requireOk_successAndServerMessage() {
        XinghuoEnvelope(code = 0).requireOk()
        val thrown =
            runCatching { XinghuoEnvelope(code = 1, msg = "账号或密码错误").requireOk() }
                .exceptionOrNull()
        assertEquals("账号或密码错误", thrown?.message)
        val fallback =
            runCatching { XinghuoEnvelope(code = 1, msg = null).requireOk() }
                .exceptionOrNull()
        assertEquals("操作失败", fallback?.message)
    }

    @Test
    fun requireData_decodesPayload() {
        val envelope =
            XinghuoEnvelope(
                code = 0,
                data =
                    buildJsonObject {
                        put("id", 453)
                    },
            )
        val bound = envelope.requireData(XinghuoMachineBoundDto.serializer())
        assertEquals(453L, bound.id)
    }

    @Test
    fun requireData_missingPayloadFails() {
        val thrown =
            runCatching {
                XinghuoEnvelope(
                    code = 0,
                    data = null,
                ).requireData(XinghuoMachineBoundDto.serializer())
            }.exceptionOrNull()
        assertTrue(thrown is IllegalStateException)
    }

    @Test
    fun sessionFlags_byCode() {
        assertTrue(XinghuoEnvelope(code = 0).isOk)
        assertTrue(XinghuoEnvelope(code = 401).isUnauthorized)
        assertTrue(!XinghuoEnvelope(code = 401).isOk)
    }
}
