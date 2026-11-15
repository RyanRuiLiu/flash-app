package com.ryanliu.flash.penguinlife.data

import org.junit.Assert.assertEquals
import org.junit.Test

/** [nextWaterFilterGoodsId]：喝水记录卡筛选循环（设备清单反向，右到左）。 */
class PenguinLifeWaterFilterCycleTest {
    private val devices = PenguinLifeDevices.ALL

    @Test
    fun all_cyclesToRightmostDevice() {
        assertEquals("1100953319", nextWaterFilterGoodsId(null, devices))
    }

    @Test
    fun rightDevice_cyclesToMiddleDevice() {
        assertEquals("1100953318", nextWaterFilterGoodsId("1100953319", devices))
    }

    @Test
    fun middleDevice_cyclesToLeftDevice() {
        assertEquals("1100953315", nextWaterFilterGoodsId("1100953318", devices))
    }

    @Test
    fun leftDevice_cyclesBackToAll() {
        assertEquals(null, nextWaterFilterGoodsId("1100953315", devices))
    }

    @Test
    fun unknownGoodsId_isTreatedAsAll() {
        assertEquals("1100953319", nextWaterFilterGoodsId("stale-goods-id", devices))
    }
}
