package com.ryanliu.flash.penguinlife.data

import com.ryanliu.flash.penguinlife.remote.PenguinLifeApiConfig
import com.ryanliu.flash.penguinlife.remote.PenguinLifeApiEnvelope
import com.ryanliu.flash.penguinlife.remote.PenguinLifeError
import com.ryanliu.flash.penguinlife.remote.PenguinLifeRemoteDataSource
import java.math.BigDecimal
import kotlinx.serialization.json.JsonObject

/** 账户概要：用户名、打码手机号、余额（元）、代币（元）。 */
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
     * 拉取账户概要；解析失败视为业务错误。
     */
    suspend fun fetchAccountInfo(): Result<PenguinLifeAccountInfo> =
        remote
            .userInfo(fields = emptyMap())
            .mapCatching { envelope ->
                envelope.requireSuccess()
                val document = requireDocument(envelope)
                PenguinLifeAccountInfo(
                    userName = document.fieldMap.valueOf(KEY_USER_NAME).orEmpty(),
                    phone = document.fieldMap.valueOf(KEY_PHONE).orEmpty(),
                    balanceYuan = document.fieldMap.valueOf(KEY_BALANCE).orEmpty(),
                    tokenCoinYuan =
                        document.fieldMap
                            .valueOf(KEY_TOKEN_COIN)
                            ?.toBigDecimalOrNull()
                            ?.divide(BigDecimal(FEN_PER_YUAN))
                            ?.toPlainString()
                            .orEmpty(),
                )
            }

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
        const val FEN_PER_YUAN = 100L
    }
}
