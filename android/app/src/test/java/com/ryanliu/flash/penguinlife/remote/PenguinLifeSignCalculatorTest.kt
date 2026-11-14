package com.ryanliu.flash.penguinlife.remote

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 签名回归测试：钉住协议明文格式与已知向量（独立测试密钥，不使用生产值）。
 */
internal class PenguinLifeSignCalculatorTest {
    private val calculator = PenguinLifeSignCalculator(TEST_SECRET)
    private val fixedTimestamp = FIXED_TIMESTAMP

    @Test
    fun sign_emptyToken_sendCode_matchesKnownVector() {
        val sign = calculator.sign("/common/sms/sendCode", token = "", timestamp = fixedTimestamp)
        assertEquals(SEND_CODE_EMPTY_TOKEN_HEX, sign)
    }

    @Test
    fun sign_withToken_balance_matchesKnownVector() {
        val sign =
            calculator.sign("/user/balance", token = TOKEN, timestamp = fixedTimestamp)
        assertEquals(BALANCE_WITH_TOKEN_HEX, sign)
    }

    @Test
    fun sign_loginGroupEmptyToken_userReg_stillSigns() {
        val sign = calculator.sign("/user/reg", token = "", timestamp = fixedTimestamp)
        assertEquals(USER_REG_EMPTY_TOKEN_HEX, sign)
    }

    @Test
    fun sign_pathWithoutLeadingSlash_normalizes() {
        val withSlash =
            calculator.sign(
                "/common/sms/sendCode",
                token = "",
                timestamp = fixedTimestamp,
            )
        val withoutSlash =
            calculator.sign(
                "common/sms/sendCode",
                token = "",
                timestamp = fixedTimestamp,
            )
        assertEquals(withSlash, withoutSlash)
        assertEquals(SEND_CODE_EMPTY_TOKEN_HEX, withoutSlash)
    }

    @Test
    fun orderRiskSign_unlock_matchesKnownVector() {
        val sign =
            calculator.orderRiskSign(
                token = TOKEN,
                timestamp = fixedTimestamp,
                imei = "862270066969169",
                lat = "31.973454",
                lng = "120.911976",
            )
        assertEquals(ORDER_RISK_UNLOCK_HEX, sign)
    }

    @Test
    fun orderRiskSign_tradeCreate_matchesKnownVector() {
        val sign =
            calculator.orderRiskSign(
                token = TOKEN,
                timestamp = fixedTimestamp,
                imei = "imei-1",
                lat = "31.98",
                lng = "120.91",
                categoryCode = "00",
                encodedPath = "/trade/create",
            )
        assertEquals(ORDER_RISK_TRADE_CREATE_HEX, sign)
    }

    private companion object {
        const val TEST_SECRET = "test-secret-not-production"
        const val FIXED_TIMESTAMP = "1700000000000"
        const val TOKEN = "abc-token"
        const val SEND_CODE_EMPTY_TOKEN_HEX =
            "0371e1dd64952f03000bbaeff1901e9d545546bf7cb6f342eabb5b5f985f2e79"
        const val BALANCE_WITH_TOKEN_HEX =
            "745da86d348340d017ea5bfa2eae49c33fb2c2052cb5d907353098bab8733ffa"
        const val USER_REG_EMPTY_TOKEN_HEX =
            "62ed22a7b27d141bae8badd8c96fcf2a45e353900f42edb25c9cf15a0216a34f"
        const val ORDER_RISK_UNLOCK_HEX =
            "4e1f43c78f218e971dfaeebd627df9f4a3e0637b810b6316ecfa72a1a02f5ea9"
        const val ORDER_RISK_TRADE_CREATE_HEX =
            "a6de64eb6840163f0af6c611ae87955218c7dbd5be21b07c02c746005ebd6a15"
    }
}
