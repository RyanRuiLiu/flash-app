package com.ryanliu.flash.penguinlife.data.washer

/** 个人洗衣机条目：goodsId 为胖乖生活商品 id，name 为展示名。 */
data class PenguinLifeWasherPreset(
    val goodsId: String,
    val name: String,
)

/** 个人洗衣机清单：开发期配置（goodsId 为同园区洗衣机），无运行时自定义。 */
object PenguinLifeWasherDevices {
    val ALL: List<PenguinLifeWasherPreset> =
        listOf(
            PenguinLifeWasherPreset(goodsId = "1101169505", name = "4号-左"),
            PenguinLifeWasherPreset(goodsId = "1101169506", name = "5号-中"),
            PenguinLifeWasherPreset(goodsId = "1101169507", name = "6号-右"),
            PenguinLifeWasherPreset(goodsId = "1101169508", name = "7号"),
        )
}
