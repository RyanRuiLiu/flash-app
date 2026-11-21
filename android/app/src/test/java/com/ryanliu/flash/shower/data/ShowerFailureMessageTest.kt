package com.ryanliu.flash.shower.data

import org.junit.Assert.assertEquals
import org.junit.Test

/** 浴室失败文案映射回归测试：业务原文透传、空白消息与传输失败回落统一网络文案。 */
internal class ShowerFailureMessageTest {
    @Test
    fun failureMessage_illegalStateCarriesServerText() {
        assertEquals("账号占用", showerFailureMessage(IllegalStateException("账号占用")))
    }

    @Test
    fun failureMessage_blankMessageFallsBackToNetwork() {
        assertEquals(
            "网络异常，请稍后重试",
            showerFailureMessage(IllegalStateException("")),
        )
        assertEquals(
            "网络异常，请稍后重试",
            showerFailureMessage(IllegalStateException()),
        )
    }

    @Test
    fun failureMessage_transportFamilyFallsBackToNetwork() {
        assertEquals(
            "网络异常，请稍后重试",
            showerFailureMessage(java.io.IOException("dns")),
        )
    }
}
