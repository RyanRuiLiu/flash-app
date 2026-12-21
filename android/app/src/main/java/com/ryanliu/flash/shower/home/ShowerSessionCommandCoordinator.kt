package com.ryanliu.flash.shower.home

import com.ryanliu.flash.core.logging.OperationTrace
import com.ryanliu.flash.shower.data.SHOWER_COMMAND_OK_MESSAGE
import com.ryanliu.flash.shower.data.ShowerAuthRepository
import com.ryanliu.flash.shower.data.ShowerCredentialPair
import com.ryanliu.flash.shower.data.ShowerDoor
import com.ryanliu.flash.shower.data.ShowerRepository
import com.ryanliu.flash.shower.data.ShowerWaterAction
import com.ryanliu.flash.shower.data.isKnownWaterStatus
import com.ryanliu.flash.shower.data.isWaterAuthorized
import com.ryanliu.flash.shower.data.showerFailureMessage
import com.ryanliu.flash.shower.data.waterActionResultText
import com.ryanliu.flash.shower.di.ShowerCoroutineScope
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("ShowerSessionCommandCoordinator")

/**
 * 分配/结算/释放命令编排：in-flight 粒度为喷头格。
 *
 * 多账号可并行：不同喷头的命令同时进行，互不阻塞；同一格进行中重复点击忽略；
 * 分配进行中与已下发未推送确认的学号均视作占用，参与下一轮账号选择。
 */
@Singleton
@Suppress("TooManyFunctions")
class ShowerSessionCommandCoordinator
    @Inject
    constructor(
        private val repository: ShowerRepository,
        private val authRepository: ShowerAuthRepository,
        private val messageBus: ShowerHomeMessageBus,
        @ShowerCoroutineScope private val scope: CoroutineScope,
    ) {
        private val pendingDoorNosState = MutableStateFlow<Set<Int>>(emptySet())

        /** 命令进行中的喷头号集合：各格独立转圈。 */
        val pendingDoorNos: StateFlow<Set<Int>> = pendingDoorNosState.asStateFlow()

        /** 分配命令进行中或已下发未确认的学号集合：账号选择时视作占用。 */
        private val pendingAssignStudentIds = MutableStateFlow<Set<String>>(emptySet())

        /** 水控命令进行中的喷头号集合。 */
        private val waterPendingDoorNosState = MutableStateFlow<Set<Int>>(emptySet())

        /** 最近一次读板结果（doorNo → status 原始字节）；仅长按链路更新，空 map 表示未读过。 */
        private val waterBoardStatusesState = MutableStateFlow<Map<Int, Int>>(emptyMap())

        /** 水控命令进行中的喷头号集合：各格独立转圈。 */
        val waterPendingDoorNos: StateFlow<Set<Int>> = waterPendingDoorNosState.asStateFlow()

        /** 水控授权位状态（描边显示源）。 */
        val waterBoardStatuses: StateFlow<Map<Int, Int>> = waterBoardStatusesState.asStateFlow()

        /** 处理喷头整格点击（主线程调用：检查与标记同帧原子）。 */
        fun onDoorClick(door: ShowerDoor) {
            if (door.doorNo in pendingDoorNosState.value) {
                return
            }
            val credentials = repository.credentials.value
            val isConfigured =
                authRepository.session.value.isLoggedIn && credentials.pairs.isNotEmpty()
            val liveState = repository.liveState.value
            val action =
                ShowerDoorClickActions.resolve(
                    door = door,
                    doors = liveState.doors,
                    busyStudentIds = pendingAssignStudentIds.value,
                    pairs = credentials.pairs,
                    isConfigured = isConfigured,
                    deviceOnline = liveState.deviceOnline,
                )
            when (action) {
                is ShowerDoorClickAction.Assign -> {
                    launchAssign(doorNo = door.doorNo, pair = action.pair)
                }

                is ShowerDoorClickAction.Settle -> {
                    launchSettle(doorNo = door.doorNo, pair = action.pair)
                }

                ShowerDoorClickAction.Release -> {
                    launchRelease(doorNo = door.doorNo)
                }

                ShowerDoorClickAction.ShowUnconfiguredToast -> {
                    messageBus.post(UNCONFIGURED_TOAST)
                }

                ShowerDoorClickAction.AllPairsBusy -> {
                    messageBus.post(ALL_PAIRS_BUSY_TOAST)
                }

                ShowerDoorClickAction.None -> {}
            }
        }

        private fun launchAssign(
            doorNo: Int,
            pair: ShowerCredentialPair,
        ) {
            markPending(doorNo, pair.studentId)
            scope.launch {
                try {
                    withContext(OperationTrace.context("shower-assign")) {
                        OperationTrace.subEvent(
                            log,
                            "shower-assign",
                            null,
                            "shower assign start doorNo={}",
                            doorNo,
                        )
                        val result = repository.assignDoor(doorId = doorNo, pair = pair)
                        emitCommandResult(result)
                        result.fold(
                            onSuccess = {
                                awaitAssignConfirmed(doorNo = doorNo, studentId = pair.studentId)
                                OperationTrace.outcome(
                                    log,
                                    "success",
                                    "shower assign confirmed doorNo={}",
                                    doorNo,
                                )
                            },
                            onFailure = { error ->
                                OperationTrace.failure(
                                    log,
                                    error,
                                    "shower assign failed doorNo={}",
                                    doorNo,
                                )
                            },
                        )
                    }
                } finally {
                    clearPending(doorNo, pair.studentId)
                }
            }
        }

        private fun launchSettle(
            doorNo: Int,
            pair: ShowerCredentialPair,
        ) {
            markPending(doorNo, studentId = null)
            scope.launch {
                try {
                    withContext(OperationTrace.context("shower-settle")) {
                        OperationTrace.subEvent(
                            log,
                            "shower-settle",
                            null,
                            "shower settle start doorNo={}",
                            doorNo,
                        )
                        val result = repository.settleDoor(pair = pair)
                        emitCommandResult(result)
                        result.fold(
                            onSuccess = {
                                OperationTrace.outcome(
                                    log,
                                    "success",
                                    "shower settle finished doorNo={}",
                                    doorNo,
                                )
                            },
                            onFailure = { error ->
                                OperationTrace.failure(
                                    log,
                                    error,
                                    "shower settle failed doorNo={}",
                                    doorNo,
                                )
                            },
                        )
                    }
                } finally {
                    clearPending(doorNo, studentId = null)
                }
            }
        }

        private fun launchRelease(doorNo: Int) {
            markPending(doorNo, studentId = null)
            scope.launch {
                try {
                    withContext(OperationTrace.context("shower-release")) {
                        OperationTrace.subEvent(
                            log,
                            "shower-release",
                            null,
                            "shower release start doorNo={}",
                            doorNo,
                        )
                        val result = repository.releaseDoor(doorNo = doorNo)
                        emitCommandResult(result)
                        result.fold(
                            onSuccess = {
                                OperationTrace.outcome(
                                    log,
                                    "success",
                                    "shower release finished doorNo={}",
                                    doorNo,
                                )
                            },
                            onFailure = { error ->
                                OperationTrace.failure(
                                    log,
                                    error,
                                    "shower release failed doorNo={}",
                                    doorNo,
                                )
                            },
                        )
                    }
                } finally {
                    clearPending(doorNo, studentId = null)
                }
            }
        }

        private fun markPending(
            doorNo: Int,
            studentId: String?,
        ) {
            pendingDoorNosState.update { current -> current + doorNo }
            if (studentId != null) {
                pendingAssignStudentIds.update { current -> current + studentId }
            }
        }

        private fun clearPending(
            doorNo: Int,
            studentId: String?,
        ) {
            pendingDoorNosState.update { current -> current - doorNo }
            if (studentId != null) {
                pendingAssignStudentIds.update { current -> current - studentId }
            }
        }

        /**
         * 分配成功到实时帧反映之间的占用保持：命令返回时喷头列表仍是旧快照，
         * 此刻释放学号会让连续点击把同一学号再分配给别的喷头。
         *
         * 等推送显示该格已被该学号占用再返回；超时按未确认释放，实时状态以推送为准。
         */
        private suspend fun awaitAssignConfirmed(
            doorNo: Int,
            studentId: String,
        ) {
            withTimeoutOrNull(ASSIGN_CONFIRM_TIMEOUT_MS) {
                repository.liveState.first { state ->
                    state.doors.any { door ->
                        door.doorNo == doorNo &&
                            door.certno == studentId &&
                            ShowerDoorClickActions.isOccupiedState(door.state)
                    }
                }
            }
        }

        private fun emitCommandResult(result: Result<String>) {
            result.fold(
                onSuccess = { serverMessage ->
                    messageBus.post(serverMessage.ifBlank { SHOWER_COMMAND_OK_MESSAGE })
                },
                onFailure = { error ->
                    messageBus.post(showerFailureMessage(error))
                },
            )
        }

        /**
         * 处理喷头长按：按读板缓存判定方向（缓存未读时按门域初值），成功后立即读板刷新。
         *
         * 缓存授权位已置 → 断水；未置或未读取 → 授权出水；未定义高位按断水处理（紧急可用）。
         */
        fun onDoorLongClick(door: ShowerDoor) {
            if (door.doorNo in pendingDoorNosState.value ||
                door.doorNo in waterPendingDoorNosState.value
            ) {
                return
            }
            val cachedStatus = waterBoardStatusesState.value[door.doorNo]
            val authorized =
                when {
                    isKnownWaterStatus(cachedStatus) -> isWaterAuthorized(cachedStatus)
                    else -> ShowerDoorClickActions.isOccupiedState(door.state)
                }
            val action =
                if (authorized) {
                    ShowerWaterAction.CLOSE
                } else {
                    ShowerWaterAction.OPEN
                }
            setWaterPending(door.doorNo, pending = true)
            scope.launch {
                try {
                    executeWaterCommand(door = door, action = action)
                } finally {
                    setWaterPending(door.doorNo, pending = false)
                }
            }
        }

        private suspend fun executeWaterCommand(
            door: ShowerDoor,
            action: ShowerWaterAction,
        ) {
            val actionName =
                if (action == ShowerWaterAction.CLOSE) {
                    "shower-water-close"
                } else {
                    "shower-water-open"
                }
            withContext(OperationTrace.context(actionName)) {
                OperationTrace.subEvent(
                    log,
                    actionName,
                    null,
                    "shower water command start doorNo={} action={}",
                    door.doorNo,
                    action,
                )
                val commandResult =
                    when (action) {
                        ShowerWaterAction.CLOSE -> repository.waterClose(door.doorNo)
                        ShowerWaterAction.OPEN -> repository.waterOpen(door.doorNo)
                    }
                commandResult.fold(
                    onSuccess = {
                        refreshWaterBoardStatuses()
                        messageBus.post(
                            waterActionResultText(
                                action = action,
                                status = waterBoardStatusesState.value[door.doorNo],
                            ),
                        )
                        OperationTrace.outcome(
                            log,
                            "success",
                            "shower water command succeeded doorNo={} action={}",
                            door.doorNo,
                            action,
                        )
                    },
                    onFailure = { error ->
                        messageBus.post(showerFailureMessage(error))
                        OperationTrace.failure(
                            log,
                            error,
                            "shower water command failed doorNo={} action={}",
                            door.doorNo,
                            action,
                        )
                    },
                )
            }
        }

        /** 读板刷新描边数据；读失败只落日志（描边保持上一次状态）。 */
        private suspend fun refreshWaterBoardStatuses() {
            repository
                .waterDoorStatuses()
                .onSuccess { statuses ->
                    waterBoardStatusesState.value = statuses
                }.onFailure { error ->
                    OperationTrace.failure(log, error, "水控板状态刷新失败")
                }
        }

        private fun setWaterPending(
            doorNo: Int,
            pending: Boolean,
        ) {
            waterPendingDoorNosState.update { current ->
                if (pending) current + doorNo else current - doorNo
            }
        }

        private companion object {
            /** 分配成功后等实时帧确认的上限：推送每秒一轮，留数轮余量。 */
            const val ASSIGN_CONFIRM_TIMEOUT_MS = 5_000L
            const val UNCONFIGURED_TOAST = "请先在设置中登录 Ryan Liu 账号并配置账号密码"
            const val ALL_PAIRS_BUSY_TOAST = "所有配置的账号均在占用中"
        }
    }
