package dev.zophop.core.ui.miniapp

import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatRichPayload
import dev.zophop.plugin.api.miniapp.InterceptorCircuitBreaker
import dev.zophop.plugin.api.miniapp.MediaRef
import dev.zophop.plugin.api.miniapp.PipelineInterceptor
import dev.zophop.plugin.api.miniapp.RealInterceptorChain
import kotlin.concurrent.Volatile

data class OutgoingChatRequest(
    val chatId: String,
    val messageType: String,
    val body: String,
    val payload: ChatRichPayload? = null,
    val mediaRefs: List<MediaRef> = emptyList(),
)

data class ChatSendOutcome(
    val sent: Boolean,
    val messageId: String? = null,
    val errorReason: String? = null,
)

typealias ChatSendInterceptor = PipelineInterceptor<OutgoingChatRequest, ChatSendOutcome>
typealias ChatInboundInterceptor = PipelineInterceptor<ChatMessageEntity, ChatMessageEntity>

/**
 * OkHttp-style interceptor chains for outgoing and incoming chat messages.
 */
object ChatPipelines {
    @Volatile
    private var sendInterceptors: List<ChatSendInterceptor> = emptyList()

    @Volatile
    private var inboundInterceptors: List<ChatInboundInterceptor> = emptyList()

    val circuitBreaker: InterceptorCircuitBreaker = InterceptorCircuitBreaker()

    fun registerSendInterceptor(interceptor: ChatSendInterceptor) {
        sendInterceptors = sendInterceptors.filterNot { it.id == interceptor.id } + interceptor
    }

    fun unregisterSendInterceptor(id: String) {
        sendInterceptors = sendInterceptors.filterNot { it.id == id }
    }

    fun registerInboundInterceptor(interceptor: ChatInboundInterceptor) {
        inboundInterceptors = inboundInterceptors.filterNot { it.id == interceptor.id } + interceptor
    }

    fun unregisterInboundInterceptor(id: String) {
        inboundInterceptors = inboundInterceptors.filterNot { it.id == id }
    }

    suspend fun executeSendChain(
        request: OutgoingChatRequest,
        terminal: suspend (OutgoingChatRequest) -> ChatSendOutcome,
    ): ChatSendOutcome =
        if (sendInterceptors.isEmpty()) {
            terminal(request)
        } else {
            RealInterceptorChain.execute(
                interceptors = sendInterceptors,
                request = request,
                circuitBreaker = circuitBreaker,
                terminalHandler = terminal,
            )
        }

    suspend fun executeInboundChain(
        message: ChatMessageEntity,
        terminal: suspend (ChatMessageEntity) -> ChatMessageEntity = { it },
    ): ChatMessageEntity =
        if (inboundInterceptors.isEmpty()) {
            terminal(message)
        } else {
            RealInterceptorChain.execute(
                interceptors = inboundInterceptors,
                request = message,
                circuitBreaker = circuitBreaker,
                terminalHandler = terminal,
            )
        }

    fun clearAll() {
        sendInterceptors = emptyList()
        inboundInterceptors = emptyList()
        circuitBreaker.reset()
    }
}
