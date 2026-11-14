package com.ryanliu.flash.shower.data

import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton

/** 进程内当前账密快照，供拦截器同步读取。 */
@Singleton
class ShowerCredentialsHolder
    @Inject
    constructor() {
        private val ref = AtomicReference(ShowerCredentials())

        /** 当前账密；无写入时为空凭据。 */
        val credentials: ShowerCredentials
            get() = ref.get()

        fun set(credentials: ShowerCredentials) {
            ref.set(credentials)
        }
    }
