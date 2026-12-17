package com.ryanliu.flash.core.logging

import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.slf4j.MDCContext
import kotlinx.coroutines.withContext
import org.slf4j.Logger
import org.slf4j.MDC

/**
 * 业务操作边界：一个操作一个 W3C traceId，字段遵循 ECS。
 *
 * 只封装 SLF4J、MDC 与 kotlinx-coroutines-slf4j，不实现新的日志后端；
 * 文件、轮转、JSON 编码仍由 Logback 配置负责。
 */
object OperationTrace {
    private const val TRACE_ID = "trace.id"
    private const val EVENT_CATEGORY = "event.category"
    private const val EVENT_ACTION = "event.action"
    private const val EVENT_OUTCOME = "event.outcome"
    private const val ERROR_MESSAGE = "error.message"

    /** 生成操作上下文；已有 traceId 时沿用，嵌套操作与父操作同一条链路。 */
    fun context(
        action: String,
        category: String = "process",
        freshTrace: Boolean = false,
    ): MDCContext {
        val traceId =
            if (freshTrace) {
                newTraceId()
            } else {
                MDC.get(TRACE_ID) ?: newTraceId()
            }
        return MDCContext(
            mapOf(
                TRACE_ID to traceId,
                EVENT_CATEGORY to category,
                EVENT_ACTION to action,
            ),
        )
    }

    @Suppress("TooGenericExceptionCaught")
    suspend fun <T> run(
        logger: Logger,
        action: String,
        category: String = "process",
        freshTrace: Boolean = false,
        block: suspend TraceScope.() -> T,
    ): T =
        withContext(context(action, category, freshTrace)) {
            val scope = TraceScope(logger)
            logger.info("operation start")
            try {
                val result = scope.block()
                scope.finishIfNeeded()
                result
            } catch (error: CancellationException) {
                if (!scope.hasOutcome()) {
                    scope.event(action, OUTCOME_UNKNOWN, "operation cancelled")
                }
                throw error
            } catch (error: Throwable) {
                if (!scope.hasOutcome()) {
                    scope.failure(error, "operation failed")
                }
                throw error
            }
        }

    /** 独立事件（不属于某个操作），自带 traceId。 */
    fun event(
        logger: Logger,
        action: String,
        category: String,
        outcome: String?,
        message: String,
        vararg args: Any?,
    ) {
        event(logger, action, category, outcome, emptyMap(), message, *args)
    }

    /** 独立事件，附带额外 ECS 字段（如启动元数据 service.version）。 */
    fun event(
        logger: Logger,
        action: String,
        category: String,
        outcome: String?,
        fields: Map<String, String>,
        message: String,
        vararg args: Any?,
    ) {
        val previous = MDC.getCopyOfContextMap()
        val eventFields =
            buildMap {
                putAll(fields)
                put(TRACE_ID, newTraceId())
                put(EVENT_CATEGORY, category)
                put(EVENT_ACTION, action)
                if (outcome != null) {
                    put(EVENT_OUTCOME, outcome)
                }
            }
        MDC.setContextMap(eventFields)
        log(logger, outcome, message, *args)
        if (previous != null) {
            MDC.setContextMap(previous)
        } else {
            MDC.clear()
        }
    }

    /** 操作内的子事件：沿用当前 traceId，只切换 event.action 与可选结果。 */
    fun subEvent(
        logger: Logger,
        action: String,
        outcome: String?,
        message: String,
        vararg args: Any?,
    ) {
        val previousAction = MDC.get(EVENT_ACTION)
        val previousOutcome = MDC.get(EVENT_OUTCOME)
        MDC.put(EVENT_ACTION, action)
        if (outcome == null) {
            MDC.remove(EVENT_OUTCOME)
        } else {
            MDC.put(EVENT_OUTCOME, outcome)
        }
        log(logger, outcome, message, *args)
        if (previousOutcome != null) {
            MDC.put(EVENT_OUTCOME, previousOutcome)
        } else {
            MDC.remove(EVENT_OUTCOME)
        }
        if (previousAction != null) {
            MDC.put(EVENT_ACTION, previousAction)
        } else {
            MDC.remove(EVENT_ACTION)
        }
    }

    /** 操作内的子事件；当前不在操作上下文（无 trace.id）时按独立事件记录。 */
    fun subEventOrEvent(
        logger: Logger,
        action: String,
        category: String,
        outcome: String?,
        message: String,
        vararg args: Any?,
    ) {
        if (MDC.get(TRACE_ID) != null) {
            subEvent(logger, action, outcome, message, *args)
        } else {
            event(logger, action, category, outcome, message, *args)
        }
    }

    /** 当前操作的结果事件；由手动编排的操作在结束点调用。 */
    fun outcome(
        logger: Logger,
        outcome: String,
        message: String,
        vararg args: Any?,
    ) {
        MDC.put(EVENT_OUTCOME, outcome)
        log(logger, outcome, message, *args)
        MDC.remove(EVENT_OUTCOME)
    }

    /** 当前操作的失败结果事件；异常消息写入 error.message，异常堆栈随日志输出。 */
    fun failure(
        logger: Logger,
        error: Throwable?,
        message: String,
        vararg args: Any?,
    ) {
        failure(logger, error, emptyMap(), message, *args)
    }

    /** 失败结果事件；当前在操作上下文（有 trace.id）内时沿用，否则按独立事件记录。 */
    fun failureOrEvent(
        logger: Logger,
        error: Throwable?,
        action: String,
        category: String,
        message: String,
        vararg args: Any?,
    ) {
        if (MDC.get(TRACE_ID) != null) {
            failure(logger, error, message, *args)
        } else {
            event(logger, action, category, OUTCOME_FAILURE, message, *args)
        }
    }

    /** 当前操作的失败结果事件，附带额外 ECS 字段（如无异常对象时的 error.message）。 */
    fun failure(
        logger: Logger,
        error: Throwable?,
        fields: Map<String, String>,
        message: String,
        vararg args: Any?,
    ) {
        val previous = MDC.getCopyOfContextMap()
        fields.forEach { (key, value) -> MDC.put(key, value) }
        if (error != null) {
            MDC.put(ERROR_MESSAGE, error.message ?: error.javaClass.simpleName)
        }
        MDC.put(EVENT_OUTCOME, OUTCOME_FAILURE)
        if (error != null) {
            logger.warn(message, *args, error)
        } else {
            logger.warn(message, *args)
        }
        if (previous != null) {
            MDC.setContextMap(previous)
        } else {
            MDC.clear()
        }
    }

    private fun log(
        logger: Logger,
        outcome: String?,
        message: String,
        vararg args: Any?,
    ) {
        if (outcome == OUTCOME_FAILURE) {
            logger.warn(message, *args)
        } else {
            logger.info(message, *args)
        }
    }
}

private fun newTraceId(): String = UUID.randomUUID().toString().replace("-", "")

private const val OUTCOME_SUCCESS = "success"
private const val OUTCOME_FAILURE = "failure"
private const val OUTCOME_UNKNOWN = "unknown"

class TraceScope internal constructor(
    private val logger: Logger,
) {
    private var outcomeLogged = false

    fun success(
        message: String,
        vararg args: Any?,
    ) {
        outcome(OUTCOME_SUCCESS, message, *args)
    }

    fun failure(
        error: Throwable? = null,
        message: String,
        vararg args: Any?,
    ) {
        if (error != null) {
            MDC.put("error.message", error.message ?: error.javaClass.simpleName)
        }
        MDC.put("event.outcome", OUTCOME_FAILURE)
        if (error != null) {
            logger.warn(message, *args, error)
        } else {
            logger.warn(message, *args)
        }
        MDC.remove("event.outcome")
        MDC.remove("error.message")
        outcomeLogged = true
    }

    /** 子事件：带可选结果，但不作为操作最终结果。 */
    fun event(
        action: String,
        outcome: String?,
        message: String,
        vararg args: Any?,
    ) {
        val previousAction = MDC.get("event.action")
        val previousOutcome = MDC.get("event.outcome")
        MDC.put("event.action", action)
        if (outcome == null) {
            MDC.remove("event.outcome")
        } else {
            MDC.put("event.outcome", outcome)
        }
        if (outcome == OUTCOME_FAILURE) {
            logger.warn(message, *args)
        } else {
            logger.info(message, *args)
        }
        if (previousOutcome != null) {
            MDC.put("event.outcome", previousOutcome)
        } else {
            MDC.remove("event.outcome")
        }
        if (previousAction != null) {
            MDC.put("event.action", previousAction)
        } else {
            MDC.remove("event.action")
        }
    }

    internal fun hasOutcome(): Boolean = outcomeLogged

    internal fun finishIfNeeded() {
        if (!outcomeLogged) {
            outcome(OUTCOME_UNKNOWN, "operation outcome not recorded")
        }
    }

    private fun outcome(
        value: String,
        message: String,
        vararg args: Any?,
    ) {
        MDC.put("event.outcome", value)
        if (value == OUTCOME_FAILURE) {
            logger.warn(message, *args)
        } else {
            logger.info(message, *args)
        }
        MDC.remove("event.outcome")
        outcomeLogged = true
    }
}
