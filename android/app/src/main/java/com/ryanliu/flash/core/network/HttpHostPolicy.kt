package com.ryanliu.flash.core.network

import okhttp3.Dispatcher

/**
 * 应用内 HTTP/1.1 服务端的单 Host 并发上限。
 *
 * 服务端仅协商 HTTP/1.1，突发多路新连接会出现连接超时；统一由共享客户端限流排队，
 * 避免各模块各自放大并发。
 */
internal const val FLASH_HTTP_MAX_REQUESTS_PER_HOST = 2

/** 创建遵循应用统一 Host 并发策略的 OkHttp 调度器。 */
internal fun flashHttpDispatcher(): Dispatcher =
    Dispatcher().apply {
        maxRequestsPerHost = FLASH_HTTP_MAX_REQUESTS_PER_HOST
    }
