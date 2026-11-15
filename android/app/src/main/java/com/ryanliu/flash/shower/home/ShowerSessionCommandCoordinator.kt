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
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import timber.log.Timber

/** 分配/结算命令单飞（Mutex）；仅真实 HTTP 命令期间置 in-flight。 */
@Singleton
class ShowerSessionCommandCoordinator
    @Inject
    constructor(
        private val repository: ShowerRepository,
        private val messageBus: ShowerHomeMessageBus,
        @ShowerCoroutineScope private val scope: CoroutineScope,
    ) {
        private val mutex = Mutex()
        private val inFlightState = MutableStateFlow(false)
        private val pendingDoorNoState = MutableStateFlow<Int?>(null)

        /** 是否有进行中的 assign/settle。 */
        val isInFlight: StateFlow<Boolean> = inFlightState.asStateFlow()

        /** 命令进行中被点击的喷头号；命令结束后为 null。 */
        val pendingDoorNo: StateFlow<Int?> = pendingDoorNoState.asStateFlow()

        /** 处理喷头整格点击。 */
        fun onDoorClick(door: ShowerDoor) {
            scope.launch {
                if (!mutex.tryLock()) {
                    return@launch
                }
                try {
                    dispatchClick(door)
                } finally {
                    mutex.unlock()
                }
            }
        }

        private suspend fun dispatchClick(door: ShowerDoor) {
            val credentials = repository.credentials.value
            val action =
                ShowerDoorClickActions.resolve(
                    door = door,
                    doors = repository.doors.value,
                    pairs = credentials.pairs,
                    isConfigured = credentials.isConfigured,
                    deviceOnline = repository.deviceOnline.value,
                )
            when (action) {
                is ShowerDoorClickAction.Assign -> {
                    runHttpInFlight(pendingDoorNo = door.doorNo) {
                        postAssign(doorId = door.doorNo, pair = action.pair)
                    }
                }

                is ShowerDoorClickAction.Settle -> {
                    runHttpInFlight(pendingDoorNo = door.doorNo) {
                        postSettle(pair = action.pair)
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

        private suspend fun runHttpInFlight(
            pendingDoorNo: Int,
            block: suspend () -> Unit,
        ) {
            inFlightState.value = true
            pendingDoorNoState.value = pendingDoorNo
            try {
                block()
            } finally {
                inFlightState.value = false
                pendingDoorNoState.value = null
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
