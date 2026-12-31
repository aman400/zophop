package dev.zophop.plugin.api.miniapp

import dev.zophop.plugin.api.miniAppCurrentEpochMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout

/**
 * Failure handling policy for a [PipelineInterceptor] inside a [RealInterceptorChain].
 */
enum class InterceptorFailurePolicy {
    /** Re-throw the failure and abort the chain immediately. */
    FAIL_FAST,

    /** Log the failure and proceed to the next interceptor with the last valid request. */
    SKIP_AND_PROCEED,

    /** Like [SKIP_AND_PROCEED], and trip a circuit breaker after consecutive failures. */
    CIRCUIT_BREAK,
}

/**
 * Lightweight per-interceptor execution record emitted to optional telemetry listeners.
 */
data class InterceptorTelemetry(
    val interceptorId: String,
    val durationMs: Long,
    val succeeded: Boolean,
    val skippedByPredicate: Boolean = false,
    val circuitBroken: Boolean = false,
    val errorMessage: String? = null,
)

/**
 * Tracks consecutive failures for circuit-breaking interceptors.
 */
class InterceptorCircuitBreaker(
    private val failureThreshold: Int = 3,
    private val cooldownMs: Long = 60_000L,
    private val clockMs: () -> Long = ::miniAppCurrentEpochMillis,
) {
    private val failureCounts = mutableMapOf<String, Int>()
    private val openUntilMs = mutableMapOf<String, Long>()

    fun isOpen(interceptorId: String): Boolean {
        val until = openUntilMs[interceptorId] ?: return false
        if (clockMs() >= until) {
            openUntilMs.remove(interceptorId)
            failureCounts.remove(interceptorId)
            return false
        }
        return true
    }

    fun recordSuccess(interceptorId: String) {
        failureCounts.remove(interceptorId)
        openUntilMs.remove(interceptorId)
    }

    fun recordFailure(interceptorId: String) {
        val count = (failureCounts[interceptorId] ?: 0) + 1
        failureCounts[interceptorId] = count
        if (count >= failureThreshold) {
            openUntilMs[interceptorId] = clockMs() + cooldownMs
        }
    }

    fun reset(interceptorId: String? = null) {
        if (interceptorId == null) {
            failureCounts.clear()
            openUntilMs.clear()
        } else {
            failureCounts.remove(interceptorId)
            openUntilMs.remove(interceptorId)
        }
    }
}

/**
 * OkHttp-inspired suspendable interceptor for composing extensible pipelines across
 * ZopHop building blocks (Workflows, Preconditions, Credentials, Chat, Calls, P2P, Backup).
 *
 * Higher [priority] values execute earlier in the chain.
 */
fun interface PipelineInterceptor<Req, Res> {
    val id: String
        get() = this::class.simpleName ?: "anonymous"

    val priority: Int
        get() = 0

    val failurePolicy: InterceptorFailurePolicy
        get() = InterceptorFailurePolicy.SKIP_AND_PROCEED

    val timeoutMs: Long
        get() = DEFAULT_TIMEOUT_MS

    /**
     * Fast-path predicate allowing unrelated interceptors to be skipped without invoking [intercept].
     */
    fun appliesTo(request: Req): Boolean = true

    suspend fun intercept(chain: Chain<Req, Res>): Res

    interface Chain<Req, Res> {
        val request: Req

        suspend fun proceed(request: Req): Res
    }

    companion object {
        const val DEFAULT_TIMEOUT_MS = 5_000L
    }
}

/**
 * Convenience transformer that mutates/enriches the request and always delegates to [PipelineInterceptor.Chain.proceed].
 */
class RequestTransformer<Req, Res>(
    override val id: String,
    override val priority: Int = 0,
    override val failurePolicy: InterceptorFailurePolicy = InterceptorFailurePolicy.SKIP_AND_PROCEED,
    override val timeoutMs: Long = PipelineInterceptor.DEFAULT_TIMEOUT_MS,
    private val predicate: (Req) -> Boolean = { true },
    private val transform: suspend (Req) -> Req,
) : PipelineInterceptor<Req, Res> {
    override fun appliesTo(request: Req): Boolean = predicate(request)

    override suspend fun intercept(chain: PipelineInterceptor.Chain<Req, Res>): Res =
        chain.proceed(transform(chain.request))
}

/**
 * Convenience transformer that delegates first and transforms the response on the way back out.
 */
class ResponseTransformer<Req, Res>(
    override val id: String,
    override val priority: Int = 0,
    override val failurePolicy: InterceptorFailurePolicy = InterceptorFailurePolicy.SKIP_AND_PROCEED,
    override val timeoutMs: Long = PipelineInterceptor.DEFAULT_TIMEOUT_MS,
    private val predicate: (Req) -> Boolean = { true },
    private val transform: suspend (Req, Res) -> Res,
) : PipelineInterceptor<Req, Res> {
    override fun appliesTo(request: Req): Boolean = predicate(request)

    override suspend fun intercept(chain: PipelineInterceptor.Chain<Req, Res>): Res {
        val response = chain.proceed(chain.request)
        return transform(chain.request, response)
    }
}

/**
 * Executes a priority-ordered list of [PipelineInterceptor]s ending at [terminalHandler].
 */
class RealInterceptorChain<Req, Res>(
    interceptors: List<PipelineInterceptor<Req, Res>>,
    override val request: Req,
    private val index: Int = 0,
    private val terminalHandler: suspend (Req) -> Res,
    private val circuitBreaker: InterceptorCircuitBreaker? = null,
    private val onTelemetry: ((InterceptorTelemetry) -> Unit)? = null,
    private val clockMs: () -> Long = ::miniAppCurrentEpochMillis,
) : PipelineInterceptor.Chain<Req, Res> {
    private val ordered: List<PipelineInterceptor<Req, Res>> =
        if (index == 0) interceptors.sortedByDescending { it.priority } else interceptors

    override suspend fun proceed(request: Req): Res {
        if (index >= ordered.size) {
            return terminalHandler(request)
        }

        val interceptor = ordered[index]
        val next =
            RealInterceptorChain(
                interceptors = ordered,
                request = request,
                index = index + 1,
                terminalHandler = terminalHandler,
                circuitBreaker = circuitBreaker,
                onTelemetry = onTelemetry,
                clockMs = clockMs,
            )

        if (!interceptor.appliesTo(request)) {
            onTelemetry?.invoke(
                InterceptorTelemetry(
                    interceptorId = interceptor.id,
                    durationMs = 0L,
                    succeeded = true,
                    skippedByPredicate = true,
                ),
            )
            return next.proceed(request)
        }

        if (interceptor.failurePolicy == InterceptorFailurePolicy.CIRCUIT_BREAK &&
            circuitBreaker?.isOpen(interceptor.id) == true
        ) {
            onTelemetry?.invoke(
                InterceptorTelemetry(
                    interceptorId = interceptor.id,
                    durationMs = 0L,
                    succeeded = false,
                    circuitBroken = true,
                    errorMessage = "Circuit breaker open",
                ),
            )
            return next.proceed(request)
        }

        val startedAt = clockMs()
        return try {
            val result =
                if (interceptor.timeoutMs > 0L) {
                    withTimeout(interceptor.timeoutMs) { interceptor.intercept(next) }
                } else {
                    interceptor.intercept(next)
                }
            circuitBreaker?.recordSuccess(interceptor.id)
            onTelemetry?.invoke(
                InterceptorTelemetry(
                    interceptorId = interceptor.id,
                    durationMs = (clockMs() - startedAt).coerceAtLeast(0L),
                    succeeded = true,
                ),
            )
            result
        } catch (e: TimeoutCancellationException) {
            handleFailure(interceptor, next, request, startedAt, e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            handleFailure(interceptor, next, request, startedAt, e)
        }
    }

    private suspend fun handleFailure(
        interceptor: PipelineInterceptor<Req, Res>,
        next: RealInterceptorChain<Req, Res>,
        request: Req,
        startedAt: Long,
        error: Throwable,
    ): Res {
        if (interceptor.failurePolicy == InterceptorFailurePolicy.CIRCUIT_BREAK) {
            circuitBreaker?.recordFailure(interceptor.id)
        }
        onTelemetry?.invoke(
            InterceptorTelemetry(
                interceptorId = interceptor.id,
                durationMs = (clockMs() - startedAt).coerceAtLeast(0L),
                succeeded = false,
                errorMessage = error.message ?: error::class.simpleName,
            ),
        )
        return when (interceptor.failurePolicy) {
            InterceptorFailurePolicy.FAIL_FAST -> throw error
            InterceptorFailurePolicy.SKIP_AND_PROCEED,
            InterceptorFailurePolicy.CIRCUIT_BREAK,
            -> next.proceed(request)
        }
    }

    companion object {
        suspend fun <Req, Res> execute(
            interceptors: List<PipelineInterceptor<Req, Res>>,
            request: Req,
            circuitBreaker: InterceptorCircuitBreaker? = null,
            onTelemetry: ((InterceptorTelemetry) -> Unit)? = null,
            clockMs: () -> Long = ::miniAppCurrentEpochMillis,
            terminalHandler: suspend (Req) -> Res,
        ): Res =
            RealInterceptorChain(
                interceptors = interceptors,
                request = request,
                index = 0,
                terminalHandler = terminalHandler,
                circuitBreaker = circuitBreaker,
                onTelemetry = onTelemetry,
                clockMs = clockMs,
            ).proceed(request)
    }
}
