package com.ryanliu.flash.penguinlife.di

import android.content.Context
import android.os.Build
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStoreFile
import com.ryanliu.flash.core.logging.OperationTrace
import com.ryanliu.flash.core.security.FlashKeystoreSecretCipher
import com.ryanliu.flash.core.security.FlashSecretCipher
import com.ryanliu.flash.penguinlife.PenguinLifeDispenseController
import com.ryanliu.flash.penguinlife.core.PenguinLifeSessionHolder
import com.ryanliu.flash.penguinlife.data.PenguinLifeBalanceRepository
import com.ryanliu.flash.penguinlife.data.PenguinLifeDevicePreferences
import com.ryanliu.flash.penguinlife.data.PenguinLifeDeviceRepository
import com.ryanliu.flash.penguinlife.data.PenguinLifeDeviceRepositoryImpl
import com.ryanliu.flash.penguinlife.data.PenguinLifeWaterDetailCache
import com.ryanliu.flash.penguinlife.data.PenguinLifeWaterFilterStore
import com.ryanliu.flash.penguinlife.data.PenguinLifeWaterRepository
import com.ryanliu.flash.penguinlife.data.PenguinLifeWaterSyncRepository
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherLastSkuStore
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherLastSkuStoreImpl
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherOrderRepository
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherOrderRepositoryImpl
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherRunningOrderStore
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherScannedStore
import com.ryanliu.flash.penguinlife.payment.PenguinLifeAlipayGateway
import com.ryanliu.flash.penguinlife.payment.PenguinLifeWasherPaymentGateway
import com.ryanliu.flash.penguinlife.remote.PenguinLifeApiConfig
import com.ryanliu.flash.penguinlife.remote.PenguinLifeApiService
import com.ryanliu.flash.penguinlife.remote.PenguinLifeAuthInterceptor
import com.ryanliu.flash.penguinlife.remote.PenguinLifeJson
import com.ryanliu.flash.penguinlife.remote.PenguinLifeRemoteDataSource
import com.ryanliu.flash.penguinlife.remote.PenguinLifeSignCalculator
import com.ryanliu.flash.penguinlife.session.PenguinLifeLocalSessionStore
import com.ryanliu.flash.penguinlife.session.PenguinLifeSessionRepository
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.IOException
import javax.inject.Qualifier
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.Dispatcher
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import org.slf4j.LoggerFactory
import retrofit2.converter.kotlinx.serialization.asConverterFactory

private val log = LoggerFactory.getLogger("PenguinLifeModule")
private val httpLog = LoggerFactory.getLogger("PenguinLifeHttp")

/** 胖乖生活专属 DataStore 限定符。 */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class PenguinLifeDataStore

/** 胖乖生活专属 OkHttp 客户端限定符。 */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class PenguinLifeOkHttpClient

/** 胖乖生活进程级协程作用域限定符。 */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class PenguinLifeCoroutineScope

/** 胖乖生活加解密器限定符（Keystore keyAlias 隔离）。 */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class PenguinLifeSecretCipher

/** 胖乖生活 IO 调度器限定符。 */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class PenguinLifeIoDispatcher

/** 胖乖生活 Hilt 装配。 */
@Module
@InstallIn(SingletonComponent::class)
internal object PenguinLifeModule {
    private const val MAX_REQUESTS_PER_HOST = 10

    @Provides
    @Singleton
    fun provideSessionHolder(): PenguinLifeSessionHolder = PenguinLifeSessionHolder()

    @Provides
    @Singleton
    fun provideSignCalculator(): PenguinLifeSignCalculator = PenguinLifeSignCalculator()

    @Provides
    @Singleton
    fun provideAuthInterceptor(
        sessionHolder: PenguinLifeSessionHolder,
        signCalculator: PenguinLifeSignCalculator,
    ): PenguinLifeAuthInterceptor =
        PenguinLifeAuthInterceptor(
            sessionHolder = sessionHolder,
            signCalculator = signCalculator,
            phoneBrand = { Build.MANUFACTURER.ifBlank { "other" } },
        )

    @Provides
    @Singleton
    @PenguinLifeOkHttpClient
    fun provideOkHttpClient(authInterceptor: PenguinLifeAuthInterceptor): OkHttpClient {
        val dispatcher = Dispatcher()
        dispatcher.maxRequestsPerHost = MAX_REQUESTS_PER_HOST
        val builder =
            OkHttpClient
                .Builder()
                .dispatcher(dispatcher)
                .addInterceptor(authInterceptor)
        builder.addInterceptor(
            HttpLoggingInterceptor { message -> httpLog.info(message) }.apply {
                level = HttpLoggingInterceptor.Level.BODY
            },
        )
        return builder.build()
    }

    @Provides
    @Singleton
    fun provideApiService(
        @PenguinLifeOkHttpClient client: OkHttpClient,
    ): PenguinLifeApiService =
        retrofit2.Retrofit
            .Builder()
            .baseUrl(PenguinLifeApiConfig.BASE_URL.toHttpUrl())
            .client(client)
            .addConverterFactory(
                PenguinLifeJson.asConverterFactory("application/json; charset=UTF-8".toMediaType()),
            ).build()
            .create(PenguinLifeApiService::class.java)

    @Provides
    @Singleton
    fun provideRemoteDataSource(
        api: PenguinLifeApiService,
        sessionHolder: PenguinLifeSessionHolder,
    ): PenguinLifeRemoteDataSource =
        PenguinLifeRemoteDataSource(
            api = api,
            sessionHolder = sessionHolder,
        )
}

/** 胖乖生活本地数据装配。 */
@Module
@Suppress("TooManyFunctions")
@InstallIn(SingletonComponent::class)
internal object PenguinLifeDataModule {
    @Provides
    @Singleton
    @PenguinLifeSecretCipher
    fun provideSecretCipher(): FlashSecretCipher = FlashKeystoreSecretCipher(KEY_ALIAS_PENGUIN_LIFE)

    @Provides
    @Singleton
    @PenguinLifeCoroutineScope
    fun provideCoroutineScope(): CoroutineScope =
        CoroutineScope(
            SupervisorJob() +
                Dispatchers.Default +
                CoroutineExceptionHandler { _, error ->
                    OperationTrace.event(
                        logger = log,
                        action = "app-coroutine-error",
                        category = "process",
                        outcome = "failure",
                        message = "胖乖生活应用级协程未捕获异常",
                        error,
                    )
                },
        )

    @Provides
    @Singleton
    @PenguinLifeIoDispatcher
    fun provideIoDispatcher(): CoroutineDispatcher = Dispatchers.IO

    @Provides
    @Singleton
    @PenguinLifeDataStore
    fun provideDataStore(
        @ApplicationContext context: Context,
    ): DataStore<Preferences> =
        androidx.datastore.preferences.core.PreferenceDataStoreFactory.create(
            produceFile = { context.preferencesDataStoreFile(DATASTORE_FILE_NAME) },
        )

    @Provides
    @Singleton
    fun provideLocalSessionStore(
        @PenguinLifeDataStore dataStore: DataStore<Preferences>,
        sessionHolder: PenguinLifeSessionHolder,
        @PenguinLifeSecretCipher secretCipher: FlashSecretCipher,
        @PenguinLifeCoroutineScope scope: CoroutineScope,
    ): PenguinLifeLocalSessionStore {
        val store =
            PenguinLifeLocalSessionStore(
                dataStore = dataStore,
                sessionHolder = sessionHolder,
                secretCipher = secretCipher,
            )
        // 磁盘水合异步进行；HTTP 首请求经 Holder 水合门控等待，主线程不再阻塞。
        // 数据流终止（磁盘损坏等）时置位门控并落日志：请求按内存凭据继续，不做无界等待。
        scope.launch {
            try {
                dataStore.data.collect { stored -> store.syncHolder(stored) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: IllegalStateException) {
                OperationTrace.event(
                    logger = log,
                    action = "storage-read",
                    category = "database",
                    outcome = "failure",
                    message = "session data flow terminated, using in-memory session",
                    error,
                )
                store.markHydrated()
            } catch (error: IOException) {
                OperationTrace.event(
                    logger = log,
                    action = "storage-read",
                    category = "database",
                    outcome = "failure",
                    message = "session data flow terminated, using in-memory session",
                    error,
                )
                store.markHydrated()
            }
        }
        return store
    }

    @Provides
    @Singleton
    fun provideSessionRepository(
        remote: PenguinLifeRemoteDataSource,
        sessionHolder: PenguinLifeSessionHolder,
        localStore: PenguinLifeLocalSessionStore,
    ): PenguinLifeSessionRepository =
        PenguinLifeSessionRepository(
            remote = remote,
            sessionHolder = sessionHolder,
            localStore = localStore,
        )

    @Provides
    @Singleton
    fun provideWaterDetailCache(
        @PenguinLifeDataStore dataStore:
            androidx.datastore.core.DataStore<androidx.datastore.preferences.core.Preferences>,
        @PenguinLifeIoDispatcher ioDispatcher: CoroutineDispatcher,
    ): PenguinLifeWaterDetailCache =
        PenguinLifeWaterDetailCache(dataStore = dataStore, ioDispatcher = ioDispatcher)

    @Provides
    @Singleton
    fun provideWaterFilterStore(
        @PenguinLifeDataStore dataStore:
            androidx.datastore.core.DataStore<androidx.datastore.preferences.core.Preferences>,
    ): PenguinLifeWaterFilterStore = PenguinLifeWaterFilterStore(dataStore)

    @Provides
    @Singleton
    fun provideWaterRepository(
        remote: PenguinLifeRemoteDataSource,
        detailCache: PenguinLifeWaterDetailCache,
        @PenguinLifeIoDispatcher ioDispatcher: CoroutineDispatcher,
    ): PenguinLifeWaterRepository =
        PenguinLifeWaterRepository(
            remote = remote,
            detailCache = detailCache,
            ioDispatcher = ioDispatcher,
        )

    @Provides
    @Singleton
    fun provideBalanceRepository(
        remote: PenguinLifeRemoteDataSource,
    ): PenguinLifeBalanceRepository = PenguinLifeBalanceRepository(remote)

    @Provides
    @Singleton
    fun provideDeviceRepository(remote: PenguinLifeRemoteDataSource): PenguinLifeDeviceRepository =
        PenguinLifeDeviceRepositoryImpl(remote)

    @Provides
    @Singleton
    fun provideWaterSyncRepository(
        remote: PenguinLifeRemoteDataSource,
    ): PenguinLifeWaterSyncRepository = PenguinLifeWaterSyncRepository(remote)

    @Provides
    @Singleton
    fun provideDevicePreferences(
        @PenguinLifeDataStore dataStore:
            androidx.datastore.core.DataStore<androidx.datastore.preferences.core.Preferences>,
    ): PenguinLifeDevicePreferences = PenguinLifeDevicePreferences(dataStore)

    @Provides
    @Singleton
    fun provideDispenseController(
        deviceRepository: PenguinLifeDeviceRepository,
        waterSyncRepository: PenguinLifeWaterSyncRepository,
        @PenguinLifeCoroutineScope scope: CoroutineScope,
    ): PenguinLifeDispenseController =
        PenguinLifeDispenseController(
            deviceRepository = deviceRepository,
            waterSyncRepository = waterSyncRepository,
            scope = scope,
        )

    @Provides
    @Singleton
    fun provideWasherLastSkuStore(
        @PenguinLifeDataStore dataStore: DataStore<Preferences>,
    ): PenguinLifeWasherLastSkuStore = PenguinLifeWasherLastSkuStoreImpl(dataStore)

    @Provides
    @Singleton
    fun provideWasherRunningOrderStore(
        @PenguinLifeDataStore dataStore: DataStore<Preferences>,
        @PenguinLifeSecretCipher secretCipher: FlashSecretCipher,
    ): PenguinLifeWasherRunningOrderStore =
        PenguinLifeWasherRunningOrderStore(
            dataStore = dataStore,
            secretCipher = secretCipher,
        )

    @Provides
    @Singleton
    fun provideWasherScannedStore(
        @PenguinLifeDataStore dataStore: DataStore<Preferences>,
        @PenguinLifeSecretCipher secretCipher: FlashSecretCipher,
    ): PenguinLifeWasherScannedStore =
        PenguinLifeWasherScannedStore(
            dataStore = dataStore,
            secretCipher = secretCipher,
        )

    @Provides
    @Singleton
    fun provideWasherOrderRepository(
        remote: PenguinLifeRemoteDataSource,
    ): PenguinLifeWasherOrderRepository = PenguinLifeWasherOrderRepositoryImpl(remote)

    @Provides
    @Singleton
    fun provideWasherPaymentGateway(
        alipayGateway: PenguinLifeAlipayGateway,
    ): PenguinLifeWasherPaymentGateway = alipayGateway

    private const val DATASTORE_FILE_NAME = "penguin_life"
    private const val KEY_ALIAS_PENGUIN_LIFE = "penguin_life_session"
}
