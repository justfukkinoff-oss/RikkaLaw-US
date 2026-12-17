package me.rerere.tts.provider

/**
 * HTTP error returned by TTS Provider. The status code is retained for the upper layer to determine whether it is worth retrying.
 */
class TTSProviderException(
    message: String,
    val statusCode: Int,
    cause: Throwable? = null
) : Exception(message, cause) {
    val isRetryable: Boolean
        get() = statusCode == 408 || statusCode == 429 || statusCode in 500..599
}
