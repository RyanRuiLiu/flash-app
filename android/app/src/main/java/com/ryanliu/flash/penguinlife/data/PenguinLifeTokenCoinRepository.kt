package com.ryanliu.flash.penguinlife.data

import com.ryanliu.flash.penguinlife.remote.PenguinLifeApiConfig
import com.ryanliu.flash.penguinlife.remote.PenguinLifeRemoteDataSource
import kotlinx.serialization.json.JsonObject

/** 小票余额查询（user/balance 的 tokenCoin 字段，单位分）。 */
class PenguinLifeTokenCoinRepository(
    private val remote: PenguinLifeRemoteDataSource,
) {
    /**
     * 拉取小票余额（分）；缺失或解析失败返回 null（显示为 —）。
     */
    suspend fun fetchTokenCoinFen(): Result<Long?> =
        remote
            .userBalance(fields = emptyMap())
            .mapCatching { envelope ->
                envelope.requireSuccess()
                val document =
                    (envelope.data as? JsonObject)?.toInspectDocument()
                        ?: throw com.ryanliu.flash.penguinlife.remote.PenguinLifeError.Business(
                            envelope.code,
                            envelope.msg.orEmpty(),
                        )
                document.fieldMap.valueOf("tokenCoin")?.toLongOrNull()
            }
}
