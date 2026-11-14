package com.ryanliu.flash.penguinlife.remote

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 信封解析与错误映射回归测试。
 */
internal class PenguinLifeEnvelopeTest {
    @Test
    fun parse_success_keepsCodeMsgDataT() {
        val envelope =
            PenguinLifeJson.decodeFromString(
                PenguinLifeApiEnvelope.serializer(),
                """{"code":0,"msg":"成功","data":{"a":"b"},"t":123}""",
            )
        assertEquals(0, envelope.code)
        assertEquals("成功", envelope.msg)
        assertTrue(envelope.isSuccess)
        assertEquals(123L, envelope.t)
    }

    @Test
    fun parse_unknownFields_areIgnored() {
        val envelope =
            PenguinLifeJson.decodeFromString(
                PenguinLifeApiEnvelope.serializer(),
                """{"code":0,"msg":"ok","data":null,"t":1,"extra":"unknown"}""",
            )
        assertTrue(envelope.isSuccess)
    }

    @Test
    fun parse_code200_isNotSuccess() {
        val envelope =
            PenguinLifeJson.decodeFromString(
                PenguinLifeApiEnvelope.serializer(),
                """{"code":200,"msg":"wrong"}""",
            )
        assertFalse(envelope.isSuccess)
        val error = envelope.toPenguinLifeError()
        assertTrue(error is PenguinLifeError.Business)
        assertEquals(200, (error as PenguinLifeError.Business).code)
    }

    @Test
    fun toPenguinLifeError_code2_isNotLoggedIn() {
        val envelope =
            PenguinLifeJson.decodeFromString(
                PenguinLifeApiEnvelope.serializer(),
                """{"code":2,"msg":"请登录"}""",
            )
        assertTrue(envelope.toPenguinLifeError() is PenguinLifeError.NotLoggedIn)
    }

    @Test
    fun toPenguinLifeError_code1001_isInvalidSmsCode() {
        val envelope =
            PenguinLifeJson.decodeFromString(
                PenguinLifeApiEnvelope.serializer(),
                """{"code":1001,"msg":"验证码错误"}""",
            )
        assertTrue(envelope.toPenguinLifeError() is PenguinLifeError.InvalidSmsCode)
    }

    @Test
    fun decodeBooleanData_readsJsonBoolean() {
        val envelope =
            PenguinLifeJson.decodeFromString(
                PenguinLifeApiEnvelope.serializer(),
                """{"code":0,"data":true}""",
            )
        assertTrue(envelope.decodeBooleanData() == true)
    }

    @Test
    fun decodeBooleanData_readsStringBoolean() {
        val envelope =
            PenguinLifeJson.decodeFromString(
                PenguinLifeApiEnvelope.serializer(),
                """{"code":0,"data":"false"}""",
            )
        assertEquals(false, envelope.decodeBooleanData())
    }

    @Test
    fun decodeBooleanData_missingData_returnsNull() {
        val envelope =
            PenguinLifeJson.decodeFromString(
                PenguinLifeApiEnvelope.serializer(),
                """{"code":0}""",
            )
        assertNull(envelope.decodeBooleanData())
    }

    @Test
    fun requireSuccess_codeNotZero_throwsMappedError() {
        val envelope =
            PenguinLifeJson.decodeFromString(
                PenguinLifeApiEnvelope.serializer(),
                """{"code":2,"msg":"请登录"}""",
            )
        val thrown = runCatching { envelope.requireSuccess() }.exceptionOrNull()
        assertTrue(thrown is PenguinLifeError.NotLoggedIn)
    }

    @Test
    fun jsonPrimitive_booleanOrNull_readsPlainBoolean() {
        assertEquals(true, JsonPrimitive(true).booleanOrNull)
    }
}
