package com.ryanliu.flash.shower.data

import org.junit.Assert.assertEquals
import org.junit.Test

/** 账号会话展示文案回归测试。 */
internal class ShowerAuthSessionTest {
    @Test
    fun accountLabel_withName_usesName() {
        val session = ShowerAuthSession(username = "ryan", name = "Ryan")
        assertEquals("Ryan", session.accountLabel)
    }

    @Test
    fun accountLabel_withoutName_usesUsername() {
        val session = ShowerAuthSession(username = "ryan", name = "")
        assertEquals("ryan", session.accountLabel)
    }
}
