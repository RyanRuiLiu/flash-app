package com.ryanliu.flash.shower.home

import com.ryanliu.flash.shower.data.ShowerCredentialPair
import com.ryanliu.flash.shower.data.ShowerDoor
import com.ryanliu.flash.shower.data.source.remote.ShowerLiveMapping
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 浴室状态卡纯函数回归测试：内容相位、点击决策、时长文案、WSS 消息解析。 */
internal class ShowerDoorPresentationTest {
    private fun door(
        doorNo: Int = 1,
        state: String = "free",
        certno: String = "",
        openTime: Long = 0L,
    ): ShowerDoor = ShowerDoor(doorNo = doorNo, state = state, certno = certno, openTime = openTime)

    @Test
    fun phase_loadingWhileInFlight() {
        assertEquals(
            ShowerStatusContentPhase.Loading,
            ShowerDoorStatePresentation.resolveContentPhase(
                liveRefreshFailed = false,
                hasCompletedLiveRefresh = false,
                isLiveRefreshInFlight = true,
                deviceOnline = true,
                doors = listOf(door()),
            ),
        )
    }

    @Test
    fun phase_failedBeforeGrid() {
        assertEquals(
            ShowerStatusContentPhase.Message(text = "加载失败"),
            ShowerDoorStatePresentation.resolveContentPhase(
                liveRefreshFailed = true,
                hasCompletedLiveRefresh = true,
                isLiveRefreshInFlight = false,
                deviceOnline = true,
                doors = listOf(door()),
            ),
        )
    }

    @Test
    fun phase_offlineThenEmptyThenGrid() {
        val base =
            ShowerDoorStatePresentation.resolveContentPhase(
                liveRefreshFailed = false,
                hasCompletedLiveRefresh = true,
                isLiveRefreshInFlight = false,
                deviceOnline = false,
                doors = listOf(door()),
            )
        assertEquals(ShowerStatusContentPhase.Message(text = "设备离线"), base)
        val empty =
            ShowerDoorStatePresentation.resolveContentPhase(
                liveRefreshFailed = false,
                hasCompletedLiveRefresh = true,
                isLiveRefreshInFlight = false,
                deviceOnline = true,
                doors = emptyList(),
            )
        assertEquals(ShowerStatusContentPhase.Message(text = "暂无喷头"), empty)
        val grid =
            ShowerDoorStatePresentation.resolveContentPhase(
                liveRefreshFailed = false,
                hasCompletedLiveRefresh = true,
                isLiveRefreshInFlight = false,
                deviceOnline = true,
                doors = listOf(door()),
            )
        assertEquals(ShowerStatusContentPhase.Grid, grid)
    }

    @Test
    fun click_unconfiguredOrOfflineBlocked() {
        val action =
            ShowerDoorClickActions.resolve(
                door = door(),
                doors = emptyList(),
                busyStudentIds = emptySet(),
                pairs = listOf(pair("1001")),
                isConfigured = false,
                deviceOnline = true,
            )
        assertTrue(action is ShowerDoorClickAction.ShowUnconfiguredToast)
        val offline =
            ShowerDoorClickActions.resolve(
                door = door(),
                doors = emptyList(),
                busyStudentIds = emptySet(),
                pairs = listOf(pair("1001")),
                isConfigured = true,
                deviceOnline = false,
            )
        assertEquals(ShowerDoorClickAction.None, offline)
    }

    @Test
    fun click_assignFirstFreePair() {
        val occupied = door(doorNo = 1, state = "bathing", certno = "1001")
        val action =
            ShowerDoorClickActions.resolve(
                door = door(doorNo = 2),
                doors = listOf(occupied),
                busyStudentIds = emptySet(),
                pairs = listOf(pair("1001"), pair("1002")),
                isConfigured = true,
                deviceOnline = true,
            )
        assertEquals(ShowerDoorClickAction.Assign(pair("1002")), action)
    }

    @Test
    fun click_inFlightAssignmentCountsAsBusy() {
        val action =
            ShowerDoorClickActions.resolve(
                door = door(doorNo = 1),
                doors = emptyList(),
                busyStudentIds = setOf("1001", "1002"),
                pairs = listOf(pair("1001"), pair("1002")),
                isConfigured = true,
                deviceOnline = true,
            )
        assertTrue(action is ShowerDoorClickAction.AllPairsBusy)
    }

    @Test
    fun click_settleOnlyOwnSession() {
        val mine = door(doorNo = 1, state = "waiting", certno = "1001")
        val settle =
            ShowerDoorClickActions.resolve(
                door = mine,
                doors = listOf(mine),
                busyStudentIds = emptySet(),
                pairs = listOf(pair("1001")),
                isConfigured = true,
                deviceOnline = true,
            )
        assertEquals(ShowerDoorClickAction.Settle(pair("1001")), settle)
        val other = door(doorNo = 1, state = "waiting", certno = "9999")
        val releaseFallback =
            ShowerDoorClickActions.resolve(
                door = other,
                doors = listOf(other),
                busyStudentIds = emptySet(),
                pairs = listOf(pair("1001")),
                isConfigured = true,
                deviceOnline = true,
            )
        assertEquals(ShowerDoorClickAction.Release, releaseFallback)
    }

    @Test
    fun click_releaseFallbackOnlyPausedOrWaiting() {
        val paused = door(doorNo = 1, state = "paused", certno = "9999")
        assertEquals(
            ShowerDoorClickAction.Release,
            ShowerDoorClickActions.resolve(
                door = paused,
                doors = listOf(paused),
                busyStudentIds = emptySet(),
                pairs = listOf(pair("1001")),
                isConfigured = true,
                deviceOnline = true,
            ),
        )
        val bathing = door(doorNo = 1, state = "bathing", certno = "9999")
        assertEquals(
            ShowerDoorClickAction.None,
            ShowerDoorClickActions.resolve(
                door = bathing,
                doors = listOf(bathing),
                busyStudentIds = emptySet(),
                pairs = listOf(pair("1001")),
                isConfigured = true,
                deviceOnline = true,
            ),
        )
        assertEquals(
            ShowerDoorClickAction.None,
            ShowerDoorClickActions.resolve(
                door = paused,
                doors = listOf(paused),
                busyStudentIds = emptySet(),
                pairs = listOf(pair("1001")),
                isConfigured = true,
                deviceOnline = false,
            ),
        )
    }

    @Test
    fun duration_minutesAndSeconds() {
        assertEquals("59秒", ShowerDoorClickActions.formatDuration(59))
        assertEquals("1分0秒", ShowerDoorClickActions.formatDuration(60))
        assertEquals("3分25秒", ShowerDoorClickActions.formatDuration(205))
    }

    @Test
    fun assignedDuration_nonNegative() {
        // 分配时长只对活跃状态（waiting/bathing/paused）计算，空闲门恒 0。
        val assigned = door(state = "waiting", openTime = 1_000L)
        assertEquals(5L, ShowerDoorClickActions.assignedDurationSeconds(assigned, 1_005L))
        assertEquals(0L, ShowerDoorClickActions.assignedDurationSeconds(assigned, 500L))
        assertEquals(
            0L,
            ShowerDoorClickActions.assignedDurationSeconds(door(openTime = 1_000L), 1_005L),
        )
    }

    @Test
    fun liveMapping_parsesDoorUpdateFields() {
        val payload =
            buildJsonObject {
                put(
                    "doors",
                    JsonArray(
                        listOf(
                            buildJsonObject {
                                put("door_no", 3)
                                put("state", "bathing")
                                put("cert_no", "1001")
                                put("open_time", "2026-11-21T08:00:00Z")
                            },
                            // door_no 缺失的门被丢弃；完整门缺 state 回落 free。
                            buildJsonObject {
                                put("door_no", 4)
                            },
                        ),
                    ),
                )
            }
        val message =
            buildJsonObject {
                put("type", "door.update")
                put("payload", payload)
            }
        val doors = requireNotNull(ShowerLiveMapping.parseDoorUpdate(message))
        assertEquals(2, doors.size)
        assertEquals(3, doors[0].doorNo)
        assertEquals("bathing", doors[0].state)
        assertEquals("1001", doors[0].certno)
        assertTrue(doors[0].openTime > 0L)
        assertEquals(4, doors[1].doorNo)
        assertEquals("free", doors[1].state)
    }

    @Test
    fun liveMapping_doorUpdateWithoutDoorsIsIgnored() {
        val message =
            buildJsonObject {
                put("type", "door.update")
                put("payload", buildJsonObject {})
            }
        assertNull(ShowerLiveMapping.parseDoorUpdate(message))
        val empty =
            buildJsonObject {
                put("type", "door.update")
                put("payload", buildJsonObject { put("doors", JsonArray(emptyList())) })
            }
        assertEquals(emptyList<ShowerDoor>(), ShowerLiveMapping.parseDoorUpdate(empty))
    }

    @Test
    fun liveMapping_deviceOnlineFlags() {
        val message =
            buildJsonObject {
                put("type", "device.update")
                put("payload", buildJsonObject { put("online", false) })
            }
        assertEquals(false, ShowerLiveMapping.parseDeviceUpdateOnline(message))
        val missing =
            buildJsonObject {
                put("type", "device.update")
            }
        assertNull(ShowerLiveMapping.parseDeviceUpdateOnline(missing))
    }

    @Test
    fun legend_coversKnownStatesAndFallsBack() {
        assertEquals("空闲", ShowerDoorStatePresentation.legendLabel("free"))
        assertEquals("淋浴", ShowerDoorStatePresentation.legendLabel("bathing"))
        assertEquals("unknown-state", ShowerDoorStatePresentation.legendLabel("unknown-state"))
    }

    private fun pair(studentId: String): ShowerCredentialPair =
        ShowerCredentialPair(studentId = studentId, password = "123456")
}
