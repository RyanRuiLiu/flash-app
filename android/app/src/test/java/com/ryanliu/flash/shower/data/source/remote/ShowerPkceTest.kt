package com.ryanliu.flash.shower.data.source.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** PKCE 参数生成回归测试：RFC 7636 附录 B 向量与字符集约束。 */
internal class ShowerPkceTest {
    @Test
    fun challenge_matchesRfc7636AppendixBVector() {
        val verifier = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"
        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM", ShowerPkce.challenge(verifier))
    }

    @Test
    fun codeVerifier_isUrlSafeAndLongEnough() {
        val verifier = ShowerPkce.newCodeVerifier()
        assertTrue(verifier.length >= 43)
        assertTrue(verifier.all { char -> char.isLetterOrDigit() || char == '-' || char == '_' })
        assertNotEquals(verifier, ShowerPkce.newCodeVerifier())
    }

    @Test
    fun state_isRandom() {
        assertNotEquals(ShowerPkce.newState(), ShowerPkce.newState())
    }
}
