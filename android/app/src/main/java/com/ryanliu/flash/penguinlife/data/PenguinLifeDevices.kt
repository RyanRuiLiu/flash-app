package com.ryanliu.flash.penguinlife.data

/** 个人设备条目：goodsId 为胖乖生活商品 id，name 为展示名。 */
data class PenguinLifeDevice(
    val goodsId: String,
    val name: String,
)

/** 个人设备清单：开发期配置（goodsId 取自旧版实测），无运行时自定义。 */
internal object PenguinLifeDevices {
    val ALL: List<PenguinLifeDevice> =
        listOf(
            PenguinLifeDevice(goodsId = "1100953315", name = "28-2左"),
            PenguinLifeDevice(goodsId = "1100953318", name = "28-2中"),
            PenguinLifeDevice(goodsId = "1100953319", name = "28-2右"),
        )
}
