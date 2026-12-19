package com.ryanliu.flash.shower.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.ryanliu.flash.core.security.PassThroughCipher
import com.ryanliu.flash.shower.data.source.local.ShowerLocalDataSource
import com.ryanliu.flash.shower.data.source.remote.ShowerAuthInterceptor
import com.ryanliu.flash.shower.data.source.remote.ShowerLiveDataSource
import com.ryanliu.flash.shower.data.source.remote.ShowerRemoteDataSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 延长服务（hold）仓库回归测试：GET 现状（含 pending/applied）、404 映射、
 * 登记/恢复的四态与成功结果、problem+json 失败原文。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
internal class ShowerRepositoryHoldTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var repository: ShowerRepositoryImpl
    private lateinit var localDataSource: ShowerLocalDataSource
    private val authSessionHolder = ShowerAuthSessionHolder()

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val credentialsHolder = ShowerCredentialsHolder()
        localDataSource = buildLocalDataSource(credentialsHolder)
        val remote = buildRemote(authSessionHolder)
        repository =
            ShowerRepositoryImpl(
                localDataSource = localDataSource,
                liveStateStore = ShowerLiveStateStore(),
                remoteDataSource = remote,
                liveDataSource =
                    ShowerLiveDataSource(
                        client = OkHttpClient(),
                        stateStore = ShowerLiveStateStore(),
                        scope = CoroutineScope(Dispatchers.IO),
                        remoteDataSource = remote,
                    ),
            )
        credentialsHolder.markHydrated()
        authSessionHolder.set(
            ShowerAuthSession(
                accessToken = TOKEN,
                refreshToken = REFRESH_TOKEN,
                username = "ryan",
                name = "Ryan",
            ),
        )
        authSessionHolder.markHydrated()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun refreshHoldStatus_appliedMarksApplied() =
        runTest {
            configureCredentials()
            server.enqueue(MockResponse().setBody(HOLD_STATUS_JSON))
            assertEquals(ShowerHoldState.APPLIED, repository.refreshHoldStatus().getOrThrow())
            assertEquals(ShowerHoldState.APPLIED, repository.holdState.value)
            val request = server.takeRequest()
            assertEquals("/api/v1/devices/$DEVICE_ID/hold", request.path)
            assertEquals("Bearer $TOKEN", request.getHeader("Authorization"))
        }

    @Test
    fun refreshHoldStatus_pendingMarksPending() =
        runTest {
            configureCredentials()
            server.enqueue(MockResponse().setBody(PENDING_STATUS_JSON))
            assertEquals(ShowerHoldState.PENDING, repository.refreshHoldStatus().getOrThrow())
            assertEquals(ShowerHoldState.PENDING, repository.holdState.value)
        }

    @Test
    fun refreshHoldStatus_404MapsToNone() =
        runTest {
            configureCredentials()
            server.enqueue(
                MockResponse()
                    .setResponseCode(404)
                    .setBody("""{"status":404,"title":"未在延长中"}"""),
            )
            assertEquals(ShowerHoldState.NONE, repository.refreshHoldStatus().getOrThrow())
            assertEquals(ShowerHoldState.NONE, repository.holdState.value)
        }

    @Test
    fun refreshHoldStatus_transportFailureKeepsState() =
        runTest {
            configureCredentials()
            server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))
            assertTrue(repository.refreshHoldStatus().isFailure)
            assertEquals(ShowerHoldState.NONE, repository.holdState.value)
        }

    @Test
    fun refreshHoldStatus_unknownStateFailsAndKeepsState() =
        runTest {
            configureCredentials()
            server.enqueue(MockResponse().setBody(HOLD_STATUS_JSON))
            repository.refreshHoldStatus().getOrThrow()
            server.enqueue(
                MockResponse().setBody("""{"device_id":"$DEVICE_ID","state":"mystery"}"""),
            )
            assertTrue(repository.refreshHoldStatus().isFailure)
            assertEquals(ShowerHoldState.APPLIED, repository.holdState.value)
        }

    @Test
    fun setHold_postsEmptyJsonAndMarksReturnedState() =
        runTest {
            configureCredentials()
            server.enqueue(MockResponse().setBody(PENDING_STATUS_JSON))
            assertEquals(ShowerHoldState.PENDING, repository.setHold().getOrThrow())
            val request = server.takeRequest()
            assertEquals("/api/v1/devices/$DEVICE_ID/hold", request.path)
            assertEquals("{}", request.body.readUtf8())
            assertEquals("Bearer $TOKEN", request.getHeader("Authorization"))
            assertEquals(ShowerHoldState.PENDING, repository.holdState.value)
        }

    @Test
    fun resumePower_marksNoneOnResumed() =
        runTest {
            configureCredentials()
            server.enqueue(MockResponse().setBody(RESUME_RESULT_JSON))
            assertEquals(ShowerResumeOutcome.RESUMED, repository.resumePower().getOrThrow())
            val request = server.takeRequest()
            assertEquals("/api/v1/devices/$DEVICE_ID/resume", request.path)
            assertEquals("Bearer $TOKEN", request.getHeader("Authorization"))
            assertEquals(ShowerHoldState.NONE, repository.holdState.value)
        }

    @Test
    fun resumePower_marksNoneOnCancelled() =
        runTest {
            configureCredentials()
            server.enqueue(MockResponse().setBody(RESUME_CANCELLED_JSON))
            assertEquals(ShowerResumeOutcome.CANCELLED, repository.resumePower().getOrThrow())
            assertEquals(ShowerHoldState.NONE, repository.holdState.value)
        }

    @Test
    fun resumePower_marksNoneOnNotHolding() =
        runTest {
            configureCredentials()
            server.enqueue(MockResponse().setBody(RESUME_NOT_HOLDING_JSON))
            assertEquals(ShowerResumeOutcome.NOT_HOLDING, repository.resumePower().getOrThrow())
            assertEquals(ShowerHoldState.NONE, repository.holdState.value)
        }

    @Test
    fun resumePower_problemKeepsState() =
        runTest {
            configureCredentials()
            server.enqueue(MockResponse().setBody(HOLD_STATUS_JSON))
            repository.refreshHoldStatus().getOrThrow()
            val problemJson =
                """
                {
                  "type": "/problems/hold-arming-pending",
                  "status": 409,
                  "title": "...",
                  "detail": "整夜布防已设置，设备时间尚未写入，请稍后重试"
                }
                """.trimIndent()
            server.enqueue(
                MockResponse()
                    .setResponseCode(409)
                    .setBody(problemJson),
            )
            val failure = repository.resumePower()
            assertTrue(failure.isFailure)
            assertEquals("整夜布防已设置，设备时间尚未写入，请稍后重试", failure.exceptionOrNull()?.message)
            assertEquals(ShowerHoldState.APPLIED, repository.holdState.value)
        }

    private suspend fun configureCredentials() {
        localDataSource.saveCredentials(
            ShowerCredentials(
                pairs = listOf(ShowerCredentialPair(studentId = "20210001", password = "123456")),
            ),
        )
    }

    private fun buildLocalDataSource(
        credentialsHolder: ShowerCredentialsHolder,
    ): ShowerLocalDataSource =
        ShowerLocalDataSource(
            dataStore =
                PreferenceDataStoreFactory.create(
                    produceFile = { tempFolder.newFile("hold_test.preferences_pb") },
                ),
            credentialsHolder = credentialsHolder,
            secretCipher = PassThroughCipher(),
        )

    private fun buildRemote(sessionHolder: ShowerAuthSessionHolder): ShowerRemoteDataSource =
        ShowerRemoteDataSource(
            client =
                OkHttpClient
                    .Builder()
                    .addInterceptor(
                        ShowerAuthInterceptor(sessionHolder),
                    ).build(),
            baseUrl = server.url("/"),
            ioDispatcher = Dispatchers.IO,
        )

    private companion object {
        const val DEVICE_ID = "1c94310a536777d6"
        const val TOKEN = "test-token"
        const val REFRESH_TOKEN = "test-refresh"

        val HOLD_STATUS_JSON =
            """
            {
              "device_id": "$DEVICE_ID",
              "state": "applied",
              "hold_source": "manual",
              "hold_started_at": "2026-11-22T15:48:22.201Z",
              "hold_offset_s": 1320,
              "resume_at": "2026-11-22T16:09:22.201Z",
              "arming_deadline": "2026-11-23T15:58:21.426Z",
              "total": 0,
              "reassigned_count": 0,
              "pending": [],
              "past_close": false,
              "idle": true
            }
            """.trimIndent()

        val PENDING_STATUS_JSON =
            """
            {
              "device_id": "$DEVICE_ID",
              "state": "pending",
              "hold_source": "manual",
              "hold_started_at": "2026-11-24T16:01:31.000Z",
              "hold_offset_s": null,
              "resume_at": "",
              "arming_deadline": "",
              "total": 0,
              "reassigned_count": 0,
              "pending": [],
              "past_close": false,
              "idle": true
            }
            """.trimIndent()

        val RESUME_RESULT_JSON =
            """
            {
              "device_id": "$DEVICE_ID",
              "previous_state": "applied",
              "outcome": "resumed",
              "clock_restored": true
            }
            """.trimIndent()

        val RESUME_CANCELLED_JSON =
            """
            {
              "device_id": "$DEVICE_ID",
              "previous_state": "pending",
              "outcome": "cancelled",
              "clock_restored": false
            }
            """.trimIndent()

        val RESUME_NOT_HOLDING_JSON =
            """
            {
              "device_id": "$DEVICE_ID",
              "previous_state": null,
              "outcome": "not-holding",
              "clock_restored": false
            }
            """.trimIndent()
    }
}
