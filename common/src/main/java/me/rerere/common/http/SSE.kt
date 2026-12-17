package me.rerere.common.http

import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.sse.EventSource
import okhttp3.sse.EventSourceListener
import okhttp3.sse.EventSources

/**
 * Represents various events in SSE connections
 */
sealed class SseEvent {
    /**
     * Connection opened successfully
     */
    data object Open : SseEvent()

    /**
     * Receive a specific event
     * @param id event ID
     * @param type event type
     * @param data event data
     */
    data class Event(val id: String?, val type: String?, val data: String) : SseEvent()

    /**
     * The connection is closed
     */
    data object Closed : SseEvent()

    /**
     * An error occurred
     * @param throwable exception information
     * @param response response in case of error (may be null)
     */
    data class Failure(val throwable: Throwable?, val response: Response?) : SseEvent()
}


/**
 * Extension function to create SSE (Server-Sent Events) connection for OkHttpClient
 * 
 * Encapsulate OkHttp's EventSource into Kotlin Flow to provide responsive SSE event flow
 * 
 * @param request HTTP request, used to establish SSE connection
 * @return Flow<SseEvent> Reactive flow containing SSE events
 */
fun OkHttpClient.sseFlow(request: Request): Flow<SseEvent> {
    return callbackFlow {
        // 1. Create EventSourceListener
        // Listen to various events of SSE connections and convert them into Flow events
        val listener = object : EventSourceListener() {
            override fun onOpen(eventSource: EventSource, response: Response) {
                // Safely send events to Flow from callbacks
                // Triggered when the connection is successfully established
                trySend(SseEvent.Open)
            }

            override fun onEvent(eventSource: EventSource, id: String?, type: String?, data: String) {
                // Triggered when receiving a data event sent by the server
                // Encapsulate the event data and send it to Flow
                trySend(SseEvent.Event(id, type, data))
            }

            override fun onClosed(eventSource: EventSource) {
                // Triggered when the connection is closed normally
                trySend(SseEvent.Closed)
                channel.close() // Close Flow channel
            }

            override fun onFailure(eventSource: EventSource, t: Throwable?, response: Response?) {
                // Triggered when a connection error occurs
                trySend(SseEvent.Failure(t, response))
                channel.close(t) // Close Flow channel with exception
            }
        }

        // 2. Create EventSource
        // Create an EventSource factory using the current OkHttpClient
        val factory = EventSources.createFactory(this@sseFlow)
        val eventSource = factory.newEventSource(request, listener)

        // 3. awaitClose is used to perform cleanup operations when the Flow is canceled
        // This block will be called when the coroutine collecting Flow is canceled
        awaitClose {
            // Close the SSE connection and release resources
            eventSource.cancel()
        }
    }
}
