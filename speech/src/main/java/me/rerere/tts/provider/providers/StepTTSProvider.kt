package me.rerere.tts.provider.providers

import android.content.Context
import android.util.Log
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.rerere.tts.model.AudioChunk
import me.rerere.tts.model.AudioFormat
import me.rerere.tts.model.TTSRequest
import me.rerere.tts.provider.TTSProvider
import me.rerere.tts.provider.TTSProviderException
import me.rerere.tts.provider.TTSProviderSetting
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

private const val TAG = "StepTTSProvider"

// The binary format returned by StepFun /v1/audio/speech is determined by responseFormat
private val JSON_MEDIA_TYPE = "application/json".toMediaType()

/**
 * Step TTS Adapter.
 *
 * Use [POST {baseUrl}/v1/audio/speech] non-streaming interface, one-time POST text, the server returns complete audio
 * Binary (mp3/wav/pcm/opus/flac). Authentication uses standard `Authorization: Bearer sk-xxx`.
 *
 * Field naming follows the camelCase convention of the official Android SDK (TtsSpeechRequest):
 * responseFormat / sampleRate / voiceLabel, etc., different from OpenAI's snake_case, switch baseUrl
 
 *
 *Official documentation:
 * - Model overview: https://platform.stepfun.com/docs/zh/guides/models/stepaudio-2.5-tts
 * - Development Guide: https://platform.stepfun.com/docs/zh/guides/developer/tts
 */
class StepTTSProvider : TTSProvider<TTSProviderSetting.Step> {
    private val httpClient = OkHttpClient.Builder()
        // One-time synthesis may be slow (long text + high-quality model), given sufficient read timeout
        .readTimeout(120, TimeUnit.SECONDS)
        .build()

    override fun generateSpeech(
        context: Context,
        providerSetting: TTSProviderSetting.Step,
        request: TTSRequest
    ): Flow<AudioChunk> = flow {
        // It is only sent when instruction is not empty; step-tts-mini / step-tts-vivid does not support this field.
        // But the server will ignore unknown fields (responseFormat also allows ignoreUnknownKeys)
        val requestBody = buildJsonObject {
            put("model", providerSetting.model)
            put("input", request.text)
            put("voice", providerSetting.voice)
            put("responseFormat", providerSetting.responseFormat)
            put("speed", providerSetting.speed)
            put("volume", providerSetting.volume)
            put("sampleRate", providerSetting.sampleRate)
            if (providerSetting.instruction.isNotBlank()) {
                put("instruction", providerSetting.instruction)
            }
        }

        Log.i(TAG, "generateSpeech: model=${providerSetting.model} voice=${providerSetting.voice} format=${providerSetting.responseFormat}")

        val httpRequest = Request.Builder()
            .url("${providerSetting.baseUrl.trimEnd('/')}/v1/audio/speech")
            .addHeader("Authorization", "Bearer ${providerSetting.apiKey}")
            .addHeader("Content-Type", "application/json")
            .addHeader("Accept", "application/octet-stream")
            .post(requestBody.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        val response = httpClient.newCall(httpRequest).execute()
        if (!response.isSuccessful) {
            // Read the error response body to facilitate troubleshooting (4xx usually returns JSON error information)
            val errorBody = runCatching { response.body?.string() }.getOrNull().orEmpty()
            throw TTSProviderException(
                message = "Step TTS request failed: HTTP ${response.code} ${response.message}. body=$errorBody",
                statusCode = response.code
            )
        }

        val audioBytes = response.body?.bytes()
            ?: throw Exception("Step TTS returned empty body")

        if (audioBytes.isEmpty()) {
            throw Exception("Step TTS returned 0 bytes")
        }

        // The format string on the StepFun side is aligned with the AudioFormat enumeration
        val audioFormat = when (providerSetting.responseFormat.lowercase()) {
            "mp3" -> AudioFormat.MP3
            "wav" -> AudioFormat.WAV
            "pcm" -> AudioFormat.PCM
            "ogg" -> AudioFormat.OGG
            "opus" -> AudioFormat.OPUS
            "aac" -> AudioFormat.AAC
            else -> AudioFormat.MP3
        }

        emit(
            AudioChunk(
                data = audioBytes,
                format = audioFormat,
                sampleRate = providerSetting.sampleRate,
                isLast = true,
                metadata = mapOf(
                    "provider" to "step",
                    "model" to providerSetting.model,
                    "voice" to providerSetting.voice,
                    "responseFormat" to providerSetting.responseFormat,
                )
            )
        )
    }
}
