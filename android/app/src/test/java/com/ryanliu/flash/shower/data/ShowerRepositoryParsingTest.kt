package com.ryanliu.flash.shower.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.ryanliu.flash.core.security.FlashSecretCipher
import com.ryanliu.flash.shower.data.source.local.ShowerLocalDataSource
import com.ryanliu.flash.shower.data.source.remote.ShowerLiveDataSource
import com.ryanliu.flash.shower.data.source.remote.ShowerRemoteDataSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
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
 * 浴室仓库解析回归测试：water/status 多板聚合、缺字段失败、命令结果文案归一。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
internal class ShowerRepositoryParsingTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var repository: ShowerRepositoryImpl

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val liveStateStore = ShowerLiveStateStore()
        val remote = buildRemote()
        repository =
            ShowerRepositoryImpl(
                localDataSource = buildLocalDataSource(),
                liveStateStore = liveStateStore,
                remoteDataSource = remote,
                // liveDataSource 仅满足构造：解析路径不触达 WSS 会话。
                liveDataSource =
                    ShowerLiveDataSource(
                        client = OkHttpClient(),
                        stateStore = liveStateStore,
                        scope = CoroutineScope(Dispatchers.IO),
                        remoteDataSource = remote,
                    ),
            )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun waterDoorStatuses_aggregatesBoardsAndSkipsIncompleteDoors() =
        runTest {
            server.enqueue(
                MockResponse().setBody(
                    """
                    {"status":"ok","data":{"boards":[
                      {"doors":[
                        {"door_no":1,"status":1},
                        {"door_no":2,"status":3},
                        {"status":5}
                      ]},
                      {"doors":[{"door_no":5,"status":0}]}
                    ]}}
                    """.trimIndent(),
                ),
            )
            val statuses = repository.waterDoorStatuses().getOrThrow()
            assertEquals(mapOf(1 to 1, 2 to 3, 5 to 0), statuses)
        }

    @Test
    fun waterDoorStatuses_missingDataOrBoardsFailsEmptyBoardsSucceed() =
        runTest {
            // 缺 data / 缺 boards 属响应异常：失败。
            server.enqueue(MockResponse().setBody("""{"status":"ok","data":{}}"""))
            assertTrue(repository.waterDoorStatuses().isFailure)
            server.enqueue(MockResponse().setBody("""{"status":"ok"}"""))
            assertTrue(repository.waterDoorStatuses().isFailure)
            // boards 为空数组是设备真实状态：成功返回空映射。
            server.enqueue(MockResponse().setBody("""{"status":"ok","data":{"boards":[]}}"""))
            assertEquals(emptyMap<Int, Int>(), repository.waterDoorStatuses().getOrThrow())
        }

    @Test
    fun assignDoor_normalizesServerMessage() =
        runTest {
            server.enqueue(
                MockResponse().setBody(
                    """{"status":"ok","terminal_message":"分配\n成功，  请知悉"}""",
                ),
            )
            val message =
                repository
                    .assignDoor(doorId = 1, pair = ShowerCredentialPair("1001", "123456"))
                    .getOrThrow()
            assertEquals("分配 成功， 请知悉", message)
        }

    @Test
    fun assignDoor_failedEnvelopeCarriesServerMessage() =
        runTest {
            // failed 信封不走异常：结果成功携带服务端终态文案，由命令编排弹给用户。
            server.enqueue(
                MockResponse().setBody(
                    """{"status":"failed","reason_code":"E1","terminal_message":"账号占用"}""",
                ),
            )
            val message =
                repository
                    .assignDoor(doorId = 1, pair = ShowerCredentialPair("1001", "123456"))
                    .getOrThrow()
            assertEquals("账号占用", message)
        }

    private fun buildLocalDataSource(): ShowerLocalDataSource =
        ShowerLocalDataSource(
            dataStore =
                PreferenceDataStoreFactory.create(
                    produceFile = { tempFolder.newFile("shower_parsing.preferences_pb") },
                ),
            credentialsHolder = ShowerCredentialsHolder(),
            secretCipher =
                object : FlashSecretCipher {
                    override fun encrypt(plaintext: String) = "enc:$plaintext"

                    override fun decrypt(ciphertext: String) = ciphertext.removePrefix("enc:")
                },
        )

    private fun buildRemote(): ShowerRemoteDataSource =
        ShowerRemoteDataSource(
            client = OkHttpClient(),
            baseUrl = server.url("/"),
            ioDispatcher = Dispatchers.IO,
        )
}
