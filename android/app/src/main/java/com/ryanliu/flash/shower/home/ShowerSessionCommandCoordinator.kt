package com.ryanliu.flash.shower.home

import com.ryanliu.flash.shower.data.ShowerCredentialPair
import com.ryanliu.flash.shower.data.ShowerDoor
import com.ryanliu.flash.shower.data.ShowerRepository
import com.ryanliu.flash.shower.data.showerFailureMessage
import com.ryanliu.flash.shower.di.ShowerCoroutineScope
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * 分配/结算命令编排：in-flight 粒度为喷头格。
 *
 * 多账号可并行：不同喷头的命令同时进行，互不阻塞；同一格进行中重复点击忽略；
 * 分配进行中的学号视作占用，参与下一轮账号选择。
 */
@Singleton
class ShowerSessionCommandCoordinator
    @Inject
    constructor(
        private val repository: ShowerRepository,
        private val messageBus: ShowerHomeMessageBus,
        @ShowerCoroutineScope private val scope: CoroutineScope,
    ) {
        private val pendingDoorNosState = MutableStateFlow<Set<Int>>(emptySet())

        /** 命令进行中的喷头号集合：各格独立转圈。 */
        val pendingDoorNos: StateFlow<Set<Int>> = pendingDoorNosState.asStateFlow()

        /** 分配命令进行中的学号集合：账号选择时视作占用。 */
        private val pendingAssignStudentIds = MutableStateFlow<Set<String>>(emptySet())

        /** 处理喷头整格点击（主线程调用：检查与标记同帧原子）。 */
        fun onDoorClick(door: ShowerDoor) {
            if (door.doorNo in pendingDoorNosState.value) {
                return
            }
            val credentials = repository.credentials.value
            val action =
                ShowerDoorClickActions.resolve(
                    door = door,
                    doors = repository.doors.value,
                    busyStudentIds = pendingAssignStudentIds.value,
                    pairs = credentials.pairs,
                    isConfigured = credentials.isConfigured,
                    deviceOnline = repository.deviceOnline.value,
                )
            when (action) {
                is ShowerDoorClickAction.Assign -> {
                    markPending(door.doorNo, action.pair.studentId.trim())
                    scope.launch {
                        try {
                            postAssign(doorId = door.doorNo, pair = action.pair)
                        } finally {
                            clearPending(door.doorNo, action.pair.studentId.trim())
                        }
                    }
                }

                is ShowerDoorClickAction.Settle -> {
                    markPending(door.doorNo, studentId = null)
                    scope.launch {
                        try {
                            postSettle(pair = action.pair)
                        } finally {
                            clearPending(door.doorNo, studentId = null)
                        }
                    }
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

        private suspend fun postAssign(
            doorId: Int,
            pair: ShowerCredentialPair,
        ) {
            emitCommandResult(repository.assignDoor(doorId = doorId, pair = pair))
        }

        private suspend fun postSettle(pair: ShowerCredentialPair) {
            emitCommandResult(repository.settleDoor(pair = pair))
        }

        private fun emitCommandResult(result: Result<String>) {
            result.fold(
                onSuccess = { serverMessage ->
                    messageBus.post(serverMessage.ifBlank { FALLBACK_OK })
                },
                onFailure = { error ->
                    Timber.w(error, "浴室指令失败")
                    messageBus.post(showerFailureMessage(error))
                },
            )
        }

        private companion object {
            const val UNCONFIGURED_TOAST = "请先在设置中填写 API Key 与账号密码"
            const val ALL_PAIRS_BUSY_TOAST = "所有配置的账号均在占用中"
            const val FALLBACK_OK = "操作成功"
        }
    }
