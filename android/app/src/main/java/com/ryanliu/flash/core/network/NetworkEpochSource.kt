package com.ryanliu.flash.core.network

import kotlinx.coroutines.flow.StateFlow

/** 网络代次源：刷新执行器只依赖该只读契约，测试可提供可变实现。 */
interface NetworkEpochSource {
    val networkEpoch: StateFlow<Long>
}
