package com.ryanliu.flash.penguinlife.data

import com.ryanliu.flash.penguinlife.remote.PenguinLifeError
import org.junit.Assert.assertEquals
import org.junit.Test

/** 用户文案映射回归测试：业务原文透传、空白原文与传输失败回落统一网络文案。 */
internal class PenguinLifeUserMessageTest {
    @Test
    fun userMessage_businessCarriesServerText() {
        assertEquals(
            "请登录",
            PenguinLifeError.NotLoggedIn("请登录").penguinLifeUserMessage(),
        )
        assertEquals(
            "验证码错误",
            PenguinLifeError.InvalidSmsCode("验证码错误").penguinLifeUserMessage(),
        )
        assertEquals(
            "订单已过期",
            PenguinLifeError.Business(1, "订单已过期").penguinLifeUserMessage(),
        )
    }

    @Test
    fun userMessage_blankServerTextFallsBackToNetwork() {
        // 空白原文（服务端 msg 缺失）按传输族回落：不再透出空串或以逗号开头的拼接提示。
        assertEquals(
            "网络异常，请稍后重试",
            PenguinLifeError.Business(1, "").penguinLifeUserMessage(),
        )
        assertEquals(
            "网络异常，请稍后重试",
            PenguinLifeError.NotLoggedIn("").penguinLifeUserMessage(),
        )
    }

    @Test
    fun userMessage_transportFamilyFallsBackToNetwork() {
        assertEquals(
            "网络异常，请稍后重试",
            RuntimeException("connect timeout").penguinLifeUserMessage(),
        )
        assertEquals(
            "网络异常，请稍后重试",
            PenguinLifeError.NetworkError(java.io.IOException("dns")).penguinLifeUserMessage(),
        )
    }

    @Test
    fun businessMessageOrNull_blankReturnsNull() {
        assertEquals("原文", PenguinLifeError.Business(1, "原文").penguinLifeBusinessMessageOrNull())
        assertEquals(
            null,
            PenguinLifeError.Business(1, "  ").penguinLifeBusinessMessageOrNull(),
        )
    }
}
