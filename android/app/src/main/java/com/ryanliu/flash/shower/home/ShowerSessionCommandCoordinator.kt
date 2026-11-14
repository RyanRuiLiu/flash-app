package com.ryanliu.flash.shower.home

import com.ryanliu.flash.shower.data.ShowerDoor
import com.ryanliu.flash.shower.data.ShowerRepository
import com.ryanliu.flash.shower.data.source.remote.ShowerApiConfig
import com.ryanliu.flash.shower.data.source.remote.ShowerApiEnvelope
import com.ryanliu.flash.shower.data.source.remote.ShowerRemoteDataSource
import com.ryanliu.flash.shower.di.ShowerCoroutineScope
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex

/** 分配/结算命令单飞（Mutex）；仅真实 HTTP 命令期间置 in-flight。 */
@Singleton
class ShowerSessionCommandCoordinator
    @Inject
    constructor(
        private val remoteDataSource: ShowerRemoteDataSource,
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
                    studentId = credentials.studentId.trim(),
                    isConfigured = credentials.isConfigured,
                    deviceOnline = repository.deviceOnline.value,
                )
            if (action is ShowerDoorClickAction.Assign) {
                runHttpInFlight(pendingDoorNo = door.doorNo) {
                    postAssign(doorId = action.doorId)
                }
            } else if (action is ShowerDoorClickAction.Settle) {
                runHttpInFlight(pendingDoorNo = door.doorNo) {
                    postSettle()
                }
            } else if (action is ShowerDoorClickAction.ShowUnconfiguredToast) {
                messageBus.post(UNCONFIGURED_TOAST)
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

        private suspend fun postAssign(doorId: Int) {
            val credentials = repository.credentials.value
            val result =
                remoteDataSource.postJson(
                    path = ShowerApiConfig.PATH_ASSIGN,
                    jsonBody =
                        mapOf(
                            ShowerApiConfig.FIELD_DOOR_NO to doorId,
                            ShowerApiConfig.FIELD_CERT_NO to credentials.studentId.trim(),
                            ShowerApiConfig.FIELD_PASSWORD to credentials.password,
                        ),
                )
            emitCommandResult(result)
        }

        private suspend fun postSettle() {
            val credentials = repository.credentials.value
            val result =
                remoteDataSource.postJson(
                    path = ShowerApiConfig.PATH_SETTLE,
                    jsonBody =
                        mapOf(
                            ShowerApiConfig.FIELD_CERT_NO to credentials.studentId.trim(),
                            ShowerApiConfig.FIELD_PASSWORD to credentials.password,
                        ),
                )
            emitCommandResult(result)
        }

        private fun emitCommandResult(result: Result<ShowerApiEnvelope>) {
            result.fold(
                onSuccess = { envelope ->
                    messageBus.postServerEnvelope(
                        snackbarText = envelope.snackbarText(FALLBACK_OK),
                        fallback = ShowerApiConfig.COMMAND_OK_MESSAGE,
                    )
                },
                onFailure = { error ->
                    messageBus.post(failureToastText(error))
                },
            )
        }

        private companion object {
            const val UNCONFIGURED_TOAST = "请先在设置中填写账密"
            const val FALLBACK_OK = "操作成功"

            fun failureToastText(error: Throwable): String =
                error.message?.takeIf { text -> text.isNotBlank() }
                    ?: ShowerApiConfig.NETWORK_FAILURE_MESSAGE
        }
    }
