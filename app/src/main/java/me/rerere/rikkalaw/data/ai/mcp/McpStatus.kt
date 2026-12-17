package me.rerere.rikkalaw.data.ai.mcp

sealed class McpStatus {
    data object Idle : McpStatus()
    data object Connecting : McpStatus()
    data object Connected : McpStatus()
    data class Reconnecting(val attempt: Int, val maxAttempts: Int) : McpStatus()

    /**
     * Connection/sync error.
     *
     * @param message short summary, used for inline display of the list
     * @param detail Complete error information (including cause chain and stack), used for expanded viewing and copying; null when there is no exception source
     */
    data class Error(val message: String, val detail: String? = null) : McpStatus() {
        companion object {
            fun from(throwable: Throwable, fallbackMessage: String? = null): Error {
                val summary = throwable.message?.takeIf { it.isNotBlank() }
                    ?: fallbackMessage
                    ?: throwable.javaClass.simpleName
                return Error(message = summary, detail = throwable.stackTraceToString())
            }
        }
    }

    /** The server returns 401 and requires the user to complete OAuth authorization. */
    data object NeedsAuthorization : McpStatus()

    /** OAuth authorization flow in progress (waiting for browser callback/token exchange). */
    data object Authorizing : McpStatus()
}
