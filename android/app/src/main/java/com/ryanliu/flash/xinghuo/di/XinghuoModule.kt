package com.ryanliu.flash.xinghuo.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStoreFile
import com.ryanliu.flash.core.logging.OperationTrace
import com.ryanliu.flash.core.security.FlashKeystoreSecretCipher
import com.ryanliu.flash.core.security.FlashSecretCipher
import com.ryanliu.flash.core.washerpay.WasherPayTokenProvider
import com.ryanliu.flash.xinghuo.core.XinghuoSessionHolder
import com.ryanliu.flash.xinghuo.data.XinghuoRepository
import com.ryanliu.flash.xinghuo.data.XinghuoRepositoryImpl
import com.ryanliu.flash.xinghuo.data.XinghuoWasherPayTokenProvider
import com.ryanliu.flash.xinghuo.data.source.local.XinghuoLocalDataSource
import com.ryanliu.flash.xinghuo.remote.XinghuoApiConfig
import com.ryanliu.flash.xinghuo.remote.XinghuoApiService
import com.ryanliu.flash.xinghuo.remote.XinghuoAuthInterceptor
import com.ryanliu.flash.xinghuo.remote.XinghuoJson
import com.ryanliu.flash.xinghuo.remote.XinghuoRemoteDataSource
import dagger.Binds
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
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import org.slf4j.LoggerFactory
import retrofit2.converter.kotlinx.serialization.asConverterFactory

private val log = LoggerFactory.getLogger("XinghuoModule")
private val httpLog = LoggerFactory.getLogger("XinghuoHttp")

/** 星火助手进程级协程作用域限定符。 */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class XinghuoCoroutineScope

/** 星火助手加解密器限定符（Keystore keyAlias 隔离）。 */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class XinghuoSecretCipher

/** 星火助手 DataStore 限定符。 */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class XinghuoDataStore

/** 星火助手 OkHttp 客户端限定符。 */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class XinghuoOkHttpClient

/** 星火助手模块 Hilt 装配。 */
@Module
@InstallIn(SingletonComponent::class)
@Suppress("TooManyFunctions")
internal object XinghuoModule {
    @Provides
    @Singleton
    @XinghuoCoroutineScope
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
                        message = "星火助手应用级协程未捕获异常",
                        error,
                    )
                },
        )

    @Provides
    @Singleton
    @XinghuoSecretCipher
    fun provideSecretCipher(): FlashSecretCipher = FlashKeystoreSecretCipher(KEY_ALIAS_XINGHUO)

    @Provides
    @Singleton
    @XinghuoDataStore
    fun provideDataStore(
        @ApplicationContext context: Context,
    ): DataStore<Preferences> =
        PreferenceDataStoreFactory.create(
            produceFile = { context.preferencesDataStoreFile(DATASTORE_FILE_NAME) },
        )

    @Provides
    @Singleton
    fun provideLocalDataSource(
        @XinghuoDataStore dataStore: DataStore<Preferences>,
        sessionHolder: XinghuoSessionHolder,
        @XinghuoSecretCipher secretCipher: FlashSecretCipher,
        @XinghuoCoroutineScope scope: CoroutineScope,
    ): XinghuoLocalDataSource {
        val source =
            XinghuoLocalDataSource(
                dataStore = dataStore,
                sessionHolder = sessionHolder,
                secretCipher = secretCipher,
            )
        // 磁盘水合异步进行；HTTP 首请求经 Holder 水合门控等待，主线程不再阻塞。
        // 数据流终止（磁盘损坏等）时置位门控并落日志：请求按内存会话继续，不做无界等待。
        scope.launch {
            try {
                dataStore.data.collect { stored -> source.syncHolder(stored) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: IllegalStateException) {
                OperationTrace.event(
                    logger = log,
                    action = "storage-read",
                    category = "database",
                    outcome = "failure",
                    message = "xinghuo login info data flow terminated, using in-memory session",
                    error,
                )
                sessionHolder.markHydrated()
            } catch (error: IOException) {
                OperationTrace.event(
                    logger = log,
                    action = "storage-read",
                    category = "database",
                    outcome = "failure",
                    message = "xinghuo login info data flow terminated, using in-memory session",
                    error,
                )
                sessionHolder.markHydrated()
            }
        }
        return source
    }

    @Provides
    @Singleton
    @XinghuoOkHttpClient
    fun provideOkHttpClient(sessionHolder: XinghuoSessionHolder): OkHttpClient {
        val builder =
            OkHttpClient
                .Builder()
                .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .readTimeout(COMMAND_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .writeTimeout(COMMAND_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .callTimeout(COMMAND_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .retryOnConnectionFailure(false)
                .addInterceptor(XinghuoAuthInterceptor(sessionHolder))
        builder.addInterceptor(
            HttpLoggingInterceptor { message -> httpLog.info(message) }.apply {
                level = HttpLoggingInterceptor.Level.BASIC
            },
        )
        return builder.build()
    }

    @Provides
    @Singleton
    fun provideApiService(
        @XinghuoOkHttpClient client: OkHttpClient,
    ): XinghuoApiService =
        retrofit2.Retrofit
            .Builder()
            .baseUrl(XinghuoApiConfig.BASE_URL.toHttpUrl())
            .client(client)
            .addConverterFactory(
                XinghuoJson.asConverterFactory("application/json; charset=UTF-8".toMediaType()),
            ).build()
            .create(XinghuoApiService::class.java)

    @Provides
    @Singleton
    fun provideRemoteDataSource(api: XinghuoApiService): XinghuoRemoteDataSource =
        XinghuoRemoteDataSource(api)

    @Provides
    @Singleton
    fun provideRepository(impl: XinghuoRepositoryImpl): XinghuoRepository = impl

    private const val DATASTORE_FILE_NAME = "xinghuo"
    private const val KEY_ALIAS_XINGHUO = "xinghuo_credentials"
    private const val CONNECT_TIMEOUT_SECONDS = 10L
    private const val COMMAND_TIMEOUT_SECONDS = 10L
}

/** 星火侧跨模块契约绑定。 */
@Module
@InstallIn(SingletonComponent::class)
internal abstract class XinghuoBindingsModule {
    @Binds
    @Singleton
    abstract fun bindWasherPayTokenProvider(
        impl: XinghuoWasherPayTokenProvider,
    ): WasherPayTokenProvider
}
