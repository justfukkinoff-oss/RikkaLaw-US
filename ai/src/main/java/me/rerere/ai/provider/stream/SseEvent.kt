package me.rerere.ai.provider.stream

import kotlinx.serialization.Serializable

/**
 * Server-Sent Event that is independent of specific HTTP clients.
 *
 * [event] corresponds to the `event` field of SSE; `type` in the Provider response JSON remains within [data].
 * Trace tests document this layer so it can be reused between OkHttp, Ktor or other transport implementations.
 */
@Serializable
data class SseEvent(
    val id: String? = null,
    val event: String? = null,
    val data: String,
    val retryMillis: Long? = null,
)
