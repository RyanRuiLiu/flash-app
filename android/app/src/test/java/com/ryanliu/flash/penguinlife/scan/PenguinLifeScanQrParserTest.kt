package com.ryanliu.flash.penguinlife.scan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** [PenguinLifeScanQrParser] 解析约定。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PenguinLifeScanQrParserTest {
    @Test
    fun parse_snOnAnySubdomain_returnsSn() {
        val payload =
            PenguinLifeScanQrParser.parse(
                "https://h5.qiekj.com/skip?SN=862270067104477",
            )
        assertEquals(PenguinLifeScanIdType.SN, payload?.idType)
        assertEquals("862270067104477", payload?.value)
    }

    @Test
    fun parse_rootHost_ok() {
        val payload =
            PenguinLifeScanQrParser.parse(
                "https://qiekj.com/anything?IMEI=358000000000001",
            )
        assertEquals(PenguinLifeScanIdType.IMEI, payload?.idType)
        assertEquals("358000000000001", payload?.value)
    }

    @Test
    fun parse_priority_nqtOverImeiOverSn() {
        val payload =
            PenguinLifeScanQrParser.parse(
                "https://m.qiekj.com/x?SN=s&IMEI=i&NQT=n",
            )
        assertEquals(PenguinLifeScanIdType.NQT, payload?.idType)
        assertEquals("n", payload?.value)
    }

    @Test
    fun parse_wrongHost_returnsNull() {
        assertNull(
            PenguinLifeScanQrParser.parse(
                "https://example.com/skip?SN=862270067104477",
            ),
        )
    }

    @Test
    fun parse_missingIds_returnsNull() {
        assertNull(
            PenguinLifeScanQrParser.parse("https://h5.qiekj.com/skip"),
        )
    }
}
