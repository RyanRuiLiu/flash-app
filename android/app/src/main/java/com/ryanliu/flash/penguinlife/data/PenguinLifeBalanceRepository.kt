package com.ryanliu.flash.penguinlife.data

import com.ryanliu.flash.penguinlife.remote.PenguinLifeError
import com.ryanliu.flash.penguinlife.remote.PenguinLifeRemoteDataSource
import kotlinx.serialization.json.JsonObject

/** 账户余额快照：余额为元字符串原样，小票为分，积分为整数。 */
data class PenguinLifeBalanceSnapshot(
    val balanceYuan: String?,
    val tokenCoinFen: Long?,
    val integral: Long?,
)

private const val FEN_PER_YUAN = 100L

/** 小票分 → 元文本（保留两位小数）。 */
fun formatTokenCoinFen(fen: Long): String {
    val absolute = kotlin.math.abs(fen)
    val body = "${absolute / FEN_PER_YUAN}.${(absolute % FEN_PER_YUAN).toString().padStart(2, '0')}"
    return if (fen < 0L) "-$body" else body
}

/** 账户余额查询（user/balance）。 */
class PenguinLifeBalanceRepository(
    private val remote: PenguinLifeRemoteDataSource,
) {
    suspend fun fetchBalance(): Result<PenguinLifeBalanceSnapshot> =
        remote.userBalance(fields = emptyMap()).mapCatching { envelope ->
            envelope.requireSuccess()
            val document =
                (envelope.data as? JsonObject)?.toInspectDocument()
                    ?: throw PenguinLifeError.Business(envelope.code, envelope.msg.orEmpty())
            val fields = document.fieldMap
            PenguinLifeBalanceSnapshot(
                balanceYuan = fields.valueOf("balance")?.takeIf { it.isNotBlank() },
                tokenCoinFen = fields.valueOf("tokenCoin")?.toLongOrNull(),
                integral = fields.valueOf("integral")?.toLongOrNull(),
            )
        }
}
