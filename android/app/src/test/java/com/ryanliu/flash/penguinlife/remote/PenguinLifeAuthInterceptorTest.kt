package com.ryanliu.flash.penguinlife.remote

import com.ryanliu.flash.penguinlife.core.PenguinLifeSession
import com.ryanliu.flash.penguinlife.core.PenguinLifeSessionHolder
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/**
 * 鉴权拦截器回归测试：头部组、签名与 Authorization 附加。
 */
internal class PenguinLifeAuthInterceptorTest {
    private lateinit var server: MockWebServer
    private lateinit var client: OkHttpClient
    private val sessionHolder = PenguinLifeSessionHolder()
    private val signCalculator = PenguinLifeSignCalculator(TEST_SECRET)
    private val fixedClock: () -> Long = { FIXED_TIMESTAMP.toLong() }

    @Before
    fun setUp() {
        sessionHolder.markHydrated()
        server = MockWebServer()
        server.start()
        client =
            OkHttpClient
                .Builder()
                .addInterceptor(
                    PenguinLifeAuthInterceptor(
                        sessionHolder = sessionHolder,
                        signCalculator = signCalculator,
                        phoneBrand = { TEST_PHONE_BRAND },
                        clock = fixedClock,
                    ),
                ).build()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun intercept_withoutToken_omitsAuthorization_andSigns() {
        sessionHolder.set(PenguinLifeSession())
        server.enqueue(MockResponse().setBody("{}"))
        client
            .newCall(Request.Builder().url(server.url("/common/sms/sendCode")).build())
            .execute()
            .use { response ->
                assertEquals(200, response.code)
            }
        val recorded = server.takeRequest()
        assertEquals("1.143.1", recorded.getHeader("Version"))
        assertEquals("android_app", recorded.getHeader("channel"))
        assertEquals(FIXED_TIMESTAMP, recorded.getHeader("timestamp"))
        assertEquals(TEST_PHONE_BRAND, recorded.getHeader("phoneBrand"))
        assertNull(recorded.getHeader("Authorization"))
        val expectedSign =
            signCalculator.sign("/common/sms/sendCode", token = "", timestamp = FIXED_TIMESTAMP)
        assertEquals(expectedSign, recorded.getHeader("sign"))
    }

    @Test
    fun intercept_withToken_setsAuthorization_andSignsToken() {
        sessionHolder.set(PenguinLifeSession(token = TOKEN))
        server.enqueue(MockResponse().setBody("{}"))
        client.newCall(Request.Builder().url(server.url("/user/balance")).build()).execute().use {}
        val recorded = server.takeRequest()
        assertEquals(TOKEN, recorded.getHeader("Authorization"))
        val expectedSign =
            signCalculator.sign(
                "/user/balance",
                token = TOKEN,
                timestamp = FIXED_TIMESTAMP,
            )
        assertEquals(expectedSign, recorded.getHeader("sign"))
    }

    @Test
    fun intercept_orderRiskTag_addsRiskHeaders() {
        sessionHolder.set(PenguinLifeSession(token = TOKEN))
        server.enqueue(MockResponse().setBody("{}"))
        val request =
            Request
                .Builder()
                .url(server.url("/goods/water/unlock"))
                .tag(
                    PenguinLifeOrderRisk::class.java,
                    PenguinLifeOrderRisk(
                        imei = RISK_IMEI,
                        lat = RISK_LAT,
                        lng = RISK_LNG,
                    ),
                ).build()
        client.newCall(request).execute().use {}
        val recorded = server.takeRequest()
        assertEquals(RISK_IMEI, recorded.getHeader("imei"))
        assertEquals("04", recorded.getHeader("categoryCode"))
        assertEquals(RISK_LAT, recorded.getHeader("lat"))
        assertEquals(RISK_LNG, recorded.getHeader("lng"))
        val expectedRiskSign =
            signCalculator.orderRiskSign(
                token = TOKEN,
                timestamp = FIXED_TIMESTAMP,
                imei = RISK_IMEI,
                lat = RISK_LAT,
                lng = RISK_LNG,
            )
        assertEquals(expectedRiskSign, recorded.getHeader("orderRiskSign"))
        assertEquals(FIXED_TIMESTAMP, recorded.getHeader("orderRiskTimestamp"))
    }

    @Test
    fun intercept_tokenOverrideTag_usesOverrideForAuthorizationAndSigns() {
        server.enqueue(MockResponse().setBody("{}"))
        val request =
            Request
                .Builder()
                .url(server.url("/trade/preview/v4"))
                .tag(PenguinLifeTokenOverride::class.java, PenguinLifeTokenOverride(OVERRIDE_TOKEN))
                .build()
        client.newCall(request).execute().use {}
        val recorded = server.takeRequest()
        assertEquals(OVERRIDE_TOKEN, recorded.getHeader("Authorization"))
        val expectedSign =
            signCalculator.sign(
                "/trade/preview/v4",
                token = OVERRIDE_TOKEN,
                timestamp = FIXED_TIMESTAMP,
            )
        assertEquals(expectedSign, recorded.getHeader("sign"))
    }

    @Test
    fun intercept_tokenOverrideTag_withRiskSignsOverrideToken() {
        server.enqueue(MockResponse().setBody("{}"))
        val request =
            Request
                .Builder()
                .url(server.url("/trade/create"))
                .tag(PenguinLifeTokenOverride::class.java, PenguinLifeTokenOverride(OVERRIDE_TOKEN))
                .tag(
                    PenguinLifeOrderRisk::class.java,
                    PenguinLifeOrderRisk(imei = RISK_IMEI, lat = RISK_LAT, lng = RISK_LNG),
                ).build()
        client.newCall(request).execute().use {}
        val recorded = server.takeRequest()
        assertEquals(OVERRIDE_TOKEN, recorded.getHeader("Authorization"))
        val expectedRiskSign =
            signCalculator.orderRiskSign(
                token = OVERRIDE_TOKEN,
                timestamp = FIXED_TIMESTAMP,
                imei = RISK_IMEI,
                lat = RISK_LAT,
                lng = RISK_LNG,
                encodedPath = "/trade/create",
            )
        assertEquals(expectedRiskSign, recorded.getHeader("orderRiskSign"))
    }

    private companion object {
        const val TEST_SECRET = "test-secret-not-production"
        const val FIXED_TIMESTAMP = "1700000000000"
        const val TOKEN = "abc-token"
        const val OVERRIDE_TOKEN = "pool-session-token"
        const val TEST_PHONE_BRAND = "unit-test"
        const val RISK_IMEI = "862270066969169"
        const val RISK_LAT = "31.973454"
        const val RISK_LNG = "120.911976"
    }
}
