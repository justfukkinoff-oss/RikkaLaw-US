package me.rerere.rikkalaw.data.event

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

class AppEventBus {
    private val _events = MutableSharedFlow<AppEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<AppEvent> = _events.asSharedFlow()

    suspend fun emit(event: AppEvent) {
        _events.emit(event)
    }

    /**
     * Non-pending sending, discard the event and return false when the buffer is full.
     * Used for high-frequency and loss-tolerant events (such as streaming generation updates) to avoid backpressure on the sender.
     */
    fun tryEmit(event: AppEvent): Boolean = _events.tryEmit(event)
}
