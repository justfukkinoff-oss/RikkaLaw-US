package me.rerere.tts.provider.providers

import android.content.Context
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.rerere.common.http.SseEvent
import me.rerere.common.http.sseFlow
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
import java.util.Base64
import java.util.concurrent.TimeUnit

// MiMo streaming audio using 24kHz PCM16LE as documented example
private const val MIMO_SAMPLE_RATE = 24000
private val JSON_MEDIA_TYPE = "application/json".toMediaType()
// Only care about delta.audio.data and ignore other fields.
private val mimoJson = Json { ignoreUnknownKeys = true }

@Serializable
private data class MiMoChunk(
    val choices: List<MiMoChoice> = emptyList()
)

@Serializable
private data class MiMoChoice(
    val delta: MiMoDelta? = null
)

@Serializable
private data class MiMoDelta(
    val audio: MiMoAudio? = null
)

@Serializable
private data class MiMoAudio(
    val data: String? = null
)

internal fun decodeMiMoAudioData(data: String): ByteArray? {
    val payload = data.trim()
    // [DONE] indicates the end of the stream and does not output audio
    if (payload == "[DONE]") return null
    // Data other than [DONE] is treated as a JSON fragment and will be thrown directly if parsing fails.
    val chunk = mimoJson.decodeFromString<MiMoChunk>(payload)
    val encoded = chunk.choices.firstOrNull()?.delta?.audio?.data ?: return null
    // Empty strings are treated as no audio clips
    if (encoded.isBlank()) return null
    return Base64.getDecoder().decode(encoded)
}

internal class MiMoSseProcessor(
    private val model: String,
    private val voice: String
) {
    private var hasAudio = false
    // metadata is constructed only once throughout the entire stream
    private val metadata = mapOf(
        "provider" to "mimo",
        "model" to model,
        "voice" to voice
    )

    fun process(event: SseEvent): AudioChunk? {
        return when (event) {
            is SseEvent.Open -> null
            is SseEvent.Event -> {
                // Only incremental events containing audio.data are processed and other events are ignored.
                val pcmData = decodeMiMoAudioData(event.data) ?: return null
                hasAudio = true
                AudioChunk(
                    data = pcmData,
                    format = AudioFormat.PCM,
                    sampleRate = MIMO_SAMPLE_RATE,
                    metadata = metadata
                )
            }

            is SseEvent.Closed -> {
                // If the entire stream does not have any audio clips, an error will be reported directly.
                if (!hasAudio) {
                    throw IllegalStateException("MiMo TTS returned no audio chunks")
                }
                // When the stream is closed, a final chunk is added to facilitate the end of the player.
                AudioChunk(
                    data = byteArrayOf(),
                    format = AudioFormat.PCM,
                    sampleRate = MIMO_SAMPLE_RATE,
                    isLast = true,
                    metadata = metadata
                )
            }

            is SseEvent.Failure -> {
                val statusCode = event.response?.code
                if (statusCode != null) {
                    throw TTSProviderException(
                        message = "MiMo TTS streaming failed: HTTP $statusCode",
                        statusCode = statusCode,
                        cause = event.throwable
                    )
                }
                throw event.throwable ?: Exception("MiMo TTS streaming failed")
            }
        }
    }
}

class MiMoTTSProvider : TTSProvider<TTSProviderSetting.MiMo> {
    private val httpClient = OkHttpClient.Builder()
        .readTimeout(120, TimeUnit.SECONDS)
        .build()

    // MiMo supports embedding style/audio tags in read text to control tone and emotion
    // Official documentation: https://xiaomimimo.com (audio tag control)
    override val promptGuidance: String = """
        The active text-to-speech engine (MiMo) supports emotion and style control via embedded tags.
        When you call the text_to_speech tool, you MAY enrich the "text" argument with these tags to make the speech more expressive.
        Put tags ONLY inside the tool's text argument — never in your visible reply to the user.

        Two kinds of tags:
        1. Overall style tag — place ONE at the very beginning of the text: (style) . Combine multiple styles with spaces inside the same brackets, e.g. (happy magnetic) . Brackets may be () , () or [] .
           Common styles: happy/sad/angry/fear/surprised/excited/grieved/calm/cold/sad/glorified/helpless/relieved/gentle/cold/lively/serious/lazy/playful/deep/magnetic/mellow/clear/ethereal/sweet/husky/yujie sound/shot sound/uncle sound/Taiwanese accent/Northeastern dialect/Sichuan dialect/Henan dialect/Cantonese. Custom styles are also allowed.
           For singing, the text MUST start with (singing) followed by lyrics (Chinese lyrics work best).
        2. Inline audio tags — insert [tag] anywhere to fine-tune delivery, e.g. [inhale] [deep breath] [sigh] [laugh] [chuckle] [laugh] [sneer] [sob] [choking] [trembling] [gasp] [coquettish] [tired] [shocked] .

        IMPORTANT constraints (required by this app's text pipeline):
        - Do NOT put any punctuation (,.!?,:;...) INSIDE a tag's brackets. Separate multiple styles with spaces only, e.g. write (TENSION, deep breath) NOT (TENSION, deep breath).
        - Keep inline audio tags standalone like [Laugh]; do not immediately follow a [tag] with a (…) group.
        - Do not use markdown emphasis (*, _) — it will be stripped.
        - Use tags naturally and sparingly; don't over-annotate.

        Example text argument: (Magnetic) The night is already deep [sigh] The city is still breathing. I'm the one accompanying you tonight.
    """.trimIndent()

    override fun generateSpeech(
        context: Context,
        providerSetting: TTSProviderSetting.MiMo,
        request: TTSRequest
    ): Flow<AudioChunk> = flow {
        // OpenAI compatible chat/completions SSE streaming returns audio deltas in delta.audio.data
        val requestBody = buildJsonObject {
            put("model", providerSetting.model)
            put("messages", buildJsonArray {
                add(buildJsonObject {
                    put("role", "assistant")
                    put("content", request.text)
                })
            })
            put("audio", buildJsonObject {
                put("format", "pcm16")
                put("voice", providerSetting.voice)
            })
            put("stream", true)
        }

        // baseUrl allows users to customize the path on the settings page and directly splice the path here.
        val httpRequest = Request.Builder()
            .url("${providerSetting.baseUrl}/chat/completions")
            // MiMo uses api-key header to pass token
            .addHeader("api-key", providerSetting.apiKey)
            .addHeader("Content-Type", "application/json")
            // JsonObject's toString will output a JSON string
            .post(requestBody.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        val processor = MiMoSseProcessor(
            model = providerSetting.model,
            voice = providerSetting.voice
        )

        httpClient.sseFlow(httpRequest).collect { event ->
            processor.process(event)?.let { emit(it) }
        }
    }
}
