package com.ryanliu.flash.core.network

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** 将 NetworkWatcher 绑定为刷新层使用的网络代次源。 */
@Module
@InstallIn(SingletonComponent::class)
internal abstract class NetworkEpochModule {
    @Binds
    @Singleton
    abstract fun bindNetworkEpochSource(networkWatcher: NetworkWatcher): NetworkEpochSource
}
