package com.ryanliu.flash.shower.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStoreFile
import com.ryanliu.flash.core.logging.OperationTrace
import com.ryanliu.flash.core.network.flashHttpDispatcher
import com.ryanliu.flash.core.security.FlashKeystoreSecretCipher
import com.ryanliu.flash.core.security.FlashSecretCipher
import com.ryanliu.flash.shower.data.ShowerAuthRepository
import com.ryanliu.flash.shower.data.ShowerAuthRepositoryImpl
import com.ryanliu.flash.shower.data.ShowerAuthSessionHolder
import com.ryanliu.flash.shower.data.ShowerCredentialsHolder
import com.ryanliu.flash.shower.data.ShowerLiveStateStore
import com.ryanliu.flash.shower.data.ShowerRepository
import com.ryanliu.flash.shower.data.ShowerRepositoryImpl
import com.ryanliu.flash.shower.data.ShowerTokenRefresher
import com.ryanliu.flash.shower.data.source.local.ShowerAuthLocalDataSource
import com.ryanliu.flash.shower.data.source.local.ShowerLocalDataSource
import com.ryanliu.flash.shower.data.source.remote.ShowerApiConfig
import com.ryanliu.flash.shower.data.source.remote.ShowerAuthConfig
import com.ryanliu.flash.shower.data.source.remote.ShowerAuthInterceptor
import com.ryanliu.flash.shower.data.source.remote.ShowerAuthRemoteDataSource
import com.ryanliu.flash.shower.data.source.remote.ShowerAuthenticator
import com.ryanliu.flash.shower.data.source.remote.ShowerLiveDataSource
import com.ryanliu.flash.shower.data.source.remote.ShowerRemoteDataSource
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Qualifier
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("ShowerModule")
private val httpLog = LoggerFactory.getLogger("ShowerHttp")

/** 浴室模块进程级协程作用域限定符。 */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class ShowerCoroutineScope

/** 浴室加解密器限定符（Keystore keyAlias 隔离）。 */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class ShowerSecretCipher

/** 浴室模块 IO 调度器限定符。 */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class ShowerIoDispatcher

/** 浴室账密 DataStore 限定符。 */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class ShowerDataStore

/** 浴室 WSS 长连接客户端限定符。 */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class ShowerLiveOkHttpClient

/** 浴室 HTTP 命令客户端限定符。 */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class ShowerHttpOkHttpClient

/** 浴室账号中心令牌客户端限定符。 */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class ShowerAuthHttpOkHttpClient

/** 浴室模块 Hilt 装配。 */
@Module
@InstallIn(SingletonComponent::class)
@Suppress("TooManyFunctions")
internal object ShowerModule {
    @Provides
    @Singleton
    @ShowerCoroutineScope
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
                        message = "浴室应用级协程未捕获异常",
                        error,
                    )
                },
        )

    @Provides
    @Singleton
    @ShowerIoDispatcher
    fun provideIoDispatcher(): CoroutineDispatcher = Dispatchers.IO

    @Provides
    @Singleton
    @ShowerDataStore
    fun provideDataStore(
        @ApplicationContext context: Context,
    ): DataStore<Preferences> =
        PreferenceDataStoreFactory.create(
            produceFile = { context.preferencesDataStoreFile(DATASTORE_FILE_NAME) },
        )

    @Provides
    @Singleton
    fun provideLocalDataSource(
        @ShowerDataStore dataStore: DataStore<Preferences>,
        credentialsHolder: ShowerCredentialsHolder,
        @ShowerSecretCipher secretCipher: FlashSecretCipher,
        @ShowerCoroutineScope scope: CoroutineScope,
    ): ShowerLocalDataSource {
        val source =
            ShowerLocalDataSource(
                dataStore = dataStore,
                credentialsHolder = credentialsHolder,
                secretCipher = secretCipher,
            )
        // 磁盘水合异步进行；HTTP 首请求经 Holder 水合门控等待，主线程不再阻塞。
        // 数据流终止（磁盘损坏等）时置位门控并落日志：请求按内存凭据继续，不做无界等待。
        launchDataStoreCollection(
            scope = scope,
            dataStore = dataStore,
            onStored = { stored -> source.syncHolder(stored) },
            onTerminated = { error ->
                OperationTrace.event(
                    logger = log,
                    action = "storage-read",
                    category = "database",
                    outcome = "failure",
                    message =
                        "shower credentials data flow terminated, " +
                            "using in-memory credentials",
                    error,
                )
                credentialsHolder.markHydrated()
            },
        )
        return source
    }

    @Provides
    @Singleton
    fun provideAuthLocalDataSource(
        @ShowerDataStore dataStore: DataStore<Preferences>,
        authSessionHolder: ShowerAuthSessionHolder,
        @ShowerSecretCipher secretCipher: FlashSecretCipher,
        @ShowerCoroutineScope scope: CoroutineScope,
    ): ShowerAuthLocalDataSource {
        val source =
            ShowerAuthLocalDataSource(
                dataStore = dataStore,
                sessionHolder = authSessionHolder,
                secretCipher = secretCipher,
            )
        launchDataStoreCollection(
            scope = scope,
            dataStore = dataStore,
            onStored = { stored -> source.syncHolder(stored) },
            onTerminated = { error ->
                OperationTrace.event(
                    logger = log,
                    action = "storage-read",
                    category = "database",
                    outcome = "failure",
                    message =
                        "shower auth session data flow terminated, " +
                            "using in-memory session",
                    error,
                )
                authSessionHolder.markHydrated()
            },
        )
        return source
    }

    private fun launchDataStoreCollection(
        scope: CoroutineScope,
        dataStore: DataStore<Preferences>,
        onStored: suspend (Preferences) -> Unit,
        onTerminated: (Throwable) -> Unit,
    ) {
        scope.launch {
            try {
                dataStore.data.collect { stored -> onStored(stored) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: IllegalStateException) {
                onTerminated(error)
            } catch (error: IOException) {
                onTerminated(error)
            }
        }
    }

    @Provides
    @Singleton
    @ShowerSecretCipher
    fun provideSecretCipher(): FlashSecretCipher = FlashKeystoreSecretCipher(KEY_ALIAS_SHOWER)

    @Provides
    @Singleton
    fun provideRepository(impl: ShowerRepositoryImpl): ShowerRepository = impl

    @Provides
    @Singleton
    fun provideAuthRepository(impl: ShowerAuthRepositoryImpl): ShowerAuthRepository = impl

    @Provides
    @Singleton
    fun provideTokenRefresher(impl: ShowerAuthRepositoryImpl): ShowerTokenRefresher = impl

    @Provides
    @Singleton
    @ShowerLiveOkHttpClient
    fun provideLiveOkHttpClient(): OkHttpClient =
        OkHttpClient
            .Builder()
            .connectTimeout(ShowerApiConfig.BOOTSTRAP_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.SECONDS)
            .writeTimeout(ShowerApiConfig.BOOTSTRAP_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .callTimeout(0, TimeUnit.SECONDS)
            .pingInterval(ShowerApiConfig.WSS_PING_INTERVAL_SECONDS, TimeUnit.SECONDS)
            .build()

    @Provides
    @Singleton
    @ShowerHttpOkHttpClient
    fun provideHttpOkHttpClient(
        sessionHolder: ShowerAuthSessionHolder,
        tokenRefresher: ShowerTokenRefresher,
    ): OkHttpClient =
        OkHttpClient
            .Builder()
            .dispatcher(flashHttpDispatcher())
            .connectTimeout(ShowerApiConfig.BOOTSTRAP_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(ShowerApiConfig.COMMAND_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .writeTimeout(ShowerApiConfig.COMMAND_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .callTimeout(ShowerApiConfig.COMMAND_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .authenticator(ShowerAuthenticator(tokenRefresher))
            .addInterceptor(ShowerAuthInterceptor(sessionHolder))
            .addInterceptor(
                HttpLoggingInterceptor { message -> httpLog.info(message) }.apply {
                    level = HttpLoggingInterceptor.Level.BASIC
                    redactHeader(ShowerApiConfig.HEADER_AUTHORIZATION)
                },
            ).build()

    @Provides
    @Singleton
    @ShowerAuthHttpOkHttpClient
    fun provideAuthHttpOkHttpClient(): OkHttpClient =
        OkHttpClient
            .Builder()
            .dispatcher(flashHttpDispatcher())
            .connectTimeout(ShowerApiConfig.COMMAND_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(ShowerApiConfig.COMMAND_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .writeTimeout(ShowerApiConfig.COMMAND_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .callTimeout(ShowerApiConfig.COMMAND_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .addInterceptor(
                HttpLoggingInterceptor { message -> httpLog.info(message) }.apply {
                    level = HttpLoggingInterceptor.Level.BASIC
                },
            ).build()

    @Provides
    @Singleton
    fun provideAuthRemoteDataSource(
        @ShowerAuthHttpOkHttpClient client: OkHttpClient,
        @ShowerIoDispatcher ioDispatcher: CoroutineDispatcher,
    ): ShowerAuthRemoteDataSource =
        ShowerAuthRemoteDataSource(
            client = client,
            authBaseUrl = ShowerAuthConfig.ISSUER.toHttpUrl(),
            apiBaseUrl = ShowerApiConfig.HTTPS_BASE.toHttpUrl(),
            ioDispatcher = ioDispatcher,
        )

    @Provides
    @Singleton
    fun provideRemoteDataSource(
        @ShowerHttpOkHttpClient client: OkHttpClient,
        @ShowerIoDispatcher ioDispatcher: CoroutineDispatcher,
    ): ShowerRemoteDataSource =
        ShowerRemoteDataSource(
            client = client,
            baseUrl = ShowerApiConfig.HTTPS_BASE.toHttpUrl(),
            ioDispatcher = ioDispatcher,
        )

    @Provides
    @Singleton
    fun provideLiveDataSource(
        @ShowerLiveOkHttpClient client: OkHttpClient,
        liveStateStore: ShowerLiveStateStore,
        @ShowerCoroutineScope scope: CoroutineScope,
        remoteDataSource: ShowerRemoteDataSource,
    ): ShowerLiveDataSource =
        ShowerLiveDataSource(
            client = client,
            stateStore = liveStateStore,
            scope = scope,
            remoteDataSource = remoteDataSource,
        )

    private const val DATASTORE_FILE_NAME = "remote_shower"
    private const val KEY_ALIAS_SHOWER = "remote_shower_credentials"
}
