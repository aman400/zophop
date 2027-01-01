package dev.zophop.domain.engine.plugin

import dev.zophop.domain.engine.PreconditionResult
import dev.zophop.domain.model.Credential
import dev.zophop.domain.model.Precondition
import dev.zophop.domain.model.WorkflowNode
import dev.zophop.plugin.api.ExecutionContext
import dev.zophop.plugin.api.NodeExecutionResult
import dev.zophop.plugin.api.miniapp.InterceptorCircuitBreaker
import dev.zophop.plugin.api.miniapp.PipelineInterceptor
import dev.zophop.plugin.api.miniapp.RealInterceptorChain
import java.util.concurrent.CopyOnWriteArrayList

data class NodeExecutionRequest(
    val workflowId: String,
    val node: WorkflowNode,
    val executionContext: ExecutionContext,
    val configJson: String,
)

typealias NodeExecutionInterceptor = PipelineInterceptor<NodeExecutionRequest, NodeExecutionResult>

data class PreconditionCheckRequest(
    val precondition: Precondition.PluginCheck,
    val context: ExecutionContext? = null,
)

typealias PreconditionInterceptor = PipelineInterceptor<PreconditionCheckRequest, PreconditionResult>

data class CredentialHealthRequest(
    val credential: Credential,
)

data class CredentialHealthProbeResult(
    val handled: Boolean,
    val isHealthy: Boolean = false,
    val message: String = "",
    val statusCode: Int? = null,
)

typealias CredentialHealthInterceptor = PipelineInterceptor<CredentialHealthRequest, CredentialHealthProbeResult>

/**
 * Shared OkHttp-style interceptor registries for ZopHop's workflow, precondition,
 * and credential health-check engines.
 */
object EnginePipelines {
    private val nodeInterceptors = CopyOnWriteArrayList<NodeExecutionInterceptor>()
    private val preconditionInterceptors = CopyOnWriteArrayList<PreconditionInterceptor>()
    private val credentialHealthInterceptors = CopyOnWriteArrayList<CredentialHealthInterceptor>()

    val circuitBreaker: InterceptorCircuitBreaker = InterceptorCircuitBreaker()

    fun registerNodeInterceptor(interceptor: NodeExecutionInterceptor) {
        if (nodeInterceptors.none { it.id == interceptor.id }) {
            nodeInterceptors.add(interceptor)
        }
    }

    fun unregisterNodeInterceptor(id: String) {
        nodeInterceptors.removeAll { it.id == id }
    }

    fun getNodeInterceptors(): List<NodeExecutionInterceptor> = nodeInterceptors.toList()

    fun registerPreconditionInterceptor(interceptor: PreconditionInterceptor) {
        if (preconditionInterceptors.none { it.id == interceptor.id }) {
            preconditionInterceptors.add(interceptor)
        }
    }

    fun unregisterPreconditionInterceptor(id: String) {
        preconditionInterceptors.removeAll { it.id == id }
    }

    fun getPreconditionInterceptors(): List<PreconditionInterceptor> = preconditionInterceptors.toList()

    fun registerCredentialHealthInterceptor(interceptor: CredentialHealthInterceptor) {
        if (credentialHealthInterceptors.none { it.id == interceptor.id }) {
            credentialHealthInterceptors.add(interceptor)
        }
    }

    fun unregisterCredentialHealthInterceptor(id: String) {
        credentialHealthInterceptors.removeAll { it.id == id }
    }

    fun getCredentialHealthInterceptors(): List<CredentialHealthInterceptor> =
        credentialHealthInterceptors.toList()

    suspend fun executeNodeChain(
        request: NodeExecutionRequest,
        terminal: suspend (NodeExecutionRequest) -> NodeExecutionResult,
    ): NodeExecutionResult =
        if (nodeInterceptors.isEmpty()) {
            terminal(request)
        } else {
            RealInterceptorChain.execute(
                interceptors = nodeInterceptors,
                request = request,
                circuitBreaker = circuitBreaker,
                terminalHandler = terminal,
            )
        }

    suspend fun executePreconditionChain(
        request: PreconditionCheckRequest,
        terminal: suspend (PreconditionCheckRequest) -> PreconditionResult,
    ): PreconditionResult =
        if (preconditionInterceptors.isEmpty()) {
            terminal(request)
        } else {
            RealInterceptorChain.execute(
                interceptors = preconditionInterceptors,
                request = request,
                circuitBreaker = circuitBreaker,
                terminalHandler = terminal,
            )
        }

    suspend fun executeCredentialHealthChain(
        request: CredentialHealthRequest,
        terminal: suspend (CredentialHealthRequest) -> CredentialHealthProbeResult,
    ): CredentialHealthProbeResult =
        if (credentialHealthInterceptors.isEmpty()) {
            terminal(request)
        } else {
            RealInterceptorChain.execute(
                interceptors = credentialHealthInterceptors,
                request = request,
                circuitBreaker = circuitBreaker,
                terminalHandler = terminal,
            )
        }

    fun clearAll() {
        nodeInterceptors.clear()
        preconditionInterceptors.clear()
        credentialHealthInterceptors.clear()
        circuitBreaker.reset()
    }
}
