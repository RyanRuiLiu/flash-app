package com.ryanliu.flash.penguinlife.data

import com.ryanliu.flash.penguinlife.remote.PenguinLifeApiConfig
import com.ryanliu.flash.penguinlife.remote.PenguinLifeApiEnvelope
import com.ryanliu.flash.penguinlife.remote.PenguinLifeError
import com.ryanliu.flash.penguinlife.remote.PenguinLifeRemoteDataSource
import java.math.BigDecimal
import kotlinx.serialization.json.JsonObject

/** 账户概要：用户名、打码手机号、余额（元）、小票余额（元，`tokenCoin` 分换算）。 */
data class PenguinLifeAccountInfo(
    val userName: String,
    val phone: String,
    val balanceYuan: String,
    val tokenCoinYuan: String,
)

/**
 * 账户查询：user/info 与 user/balance 的投影。
 */
class PenguinLifeAccountRepository(
    private val remote: PenguinLifeRemoteDataSource,
) {
    /**
     * 拉取账户概要：user/info（用户与余额）+ user/balance（小票余额，键在 balance 响应）。
     */
    suspend fun fetchAccountInfo(): Result<PenguinLifeAccountInfo> =
        remote
            .userInfo(fields = emptyMap())
            .mapCatching { envelope ->
                envelope.requireSuccess()
                val document = requireDocument(envelope)
                val tokenCoinYuan = fetchTokenCoinYuanOrNull()
                PenguinLifeAccountInfo(
                    userName = document.fieldMap.valueOf(KEY_USER_NAME).orEmpty(),
                    phone = document.fieldMap.valueOf(KEY_PHONE).orEmpty(),
                    balanceYuan = document.fieldMap.valueOf(KEY_BALANCE).orEmpty(),
                    tokenCoinYuan = tokenCoinYuan ?: "",
                )
            }

    /** 小票余额（分 → 元字符串）；查询失败返回 null，不阻塞账户概要。 */
    private suspend fun fetchTokenCoinYuanOrNull(): String? =
        runCatching {
            remote
                .userBalance(fields = emptyMap())
                .mapCatching { envelope ->
                    envelope.requireSuccess()
                    val document = requireDocument(envelope)
                    document.fieldMap
                        .valueOf(KEY_TOKEN_COIN)
                        ?.toLongOrNull()
                        ?.let(::formatTokenCoinFen)
                }.getOrThrow()
        }.getOrNull()

    /**
     * 拉取余额（元字符串）。
     */
    suspend fun fetchBalanceYuan(): Result<String> =
        remote
            .userBalance(fields = emptyMap())
            .mapCatching { envelope ->
                envelope.requireSuccess()
                requireDocument(envelope).fieldMap.valueOf(KEY_BALANCE).orEmpty()
            }

    private fun requireDocument(envelope: PenguinLifeApiEnvelope): PenguinLifeInspectDocument =
        (envelope.data as? JsonObject)?.toInspectDocument()
            ?: throw PenguinLifeError.Business(envelope.code, envelope.msg)

    private companion object {
        const val KEY_USER_NAME = "userName"
        const val KEY_PHONE = "phone"
        const val KEY_BALANCE = "balance"
        const val KEY_TOKEN_COIN = "tokenCoin"
    }
}

private const val FEN_PER_YUAN = 100L

/** 小票分 → 元字符串（保留两位小数，负数带符号）。 */
internal fun formatTokenCoinFen(fen: Long): String {
    val absolute = kotlin.math.abs(fen)
    val yuan = absolute / FEN_PER_YUAN
    val fraction = (absolute % FEN_PER_YUAN).toString().padStart(2, '0')
    val body = "$yuan.$fraction"
    return if (fen < 0L) "-$body" else body
}
