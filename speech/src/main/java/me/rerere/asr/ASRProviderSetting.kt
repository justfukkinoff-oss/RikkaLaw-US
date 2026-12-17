package me.rerere.asr

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.uuid.Uuid

@Serializable
sealed class ASRProviderSetting {
    abstract val id: Uuid
    abstract val name: String

    // Describes our adapter, not every API offered by this vendor.
    val supportsServerVadVoiceMode: Boolean
        get() = this is OpenAIRealtime || this is DashScope || this is Volcengine

    abstract fun copyProvider(
        id: Uuid = this.id,
        name: String = this.name,
    ): ASRProviderSetting

    @Serializable
    @SerialName("openai_realtime")
    data class OpenAIRealtime(
        override val id: Uuid = Uuid.random(),
        override val name: String = "OpenAI Realtime ASR",
        val apiKey: String = "",
        val websocketUrl: String = "wss://api.openai.com/v1/realtime?intent=transcription",
        val model: String = "gpt-4o-transcribe",
        val language: String = "",
        val prompt: String = "",
        val sampleRate: Int = 24000,
        val vadThreshold: Float = 0.5f,
        val prefixPaddingMs: Int = 300,
        val silenceDurationMs: Int = 500,
    ) : ASRProviderSetting() {
        override fun copyProvider(
            id: Uuid,
            name: String,
        ): ASRProviderSetting {
            return this.copy(
                id = id,
                name = name,
            )
        }
    }

    @Serializable
    @SerialName("dashscope")
    data class DashScope(
        override val id: Uuid = Uuid.random(),
        override val name: String = "DashScope ASR",
        val apiKey: String = "",
        val websocketUrl: String = "wss://dashscope.aliyuncs.com/api-ws/v1/realtime",
        val model: String = "qwen3-asr-flash-realtime",
        val language: String = "",
        val sampleRate: Int = 16000,
        val vadThreshold: Float = 0.0f,
        val silenceDurationMs: Int = 400,
    ) : ASRProviderSetting() {
        override fun copyProvider(
            id: Uuid,
            name: String,
        ): ASRProviderSetting {
            return this.copy(
                id = id,
                name = name,
            )
        }
    }

    /**
     * Alibaba Cloud Bailian "real-time speech recognition" WebSocket protocol (Qwen-Audio-3.x-ASR-Flash-Streaming).
     *
     * Different from [DashScope] based on OpenAI-Realtime compatible protocol, this access adopts Bailian custom protocol:
     * JSON instructions (run-task / continue-task / finish-task) + bare PCM binary audio frames,
     * The endpoint is fixed to `.../api-ws/v1/inference`. Adapt qwen-audio-3.1-asr-flash-streaming.
     *
     * Document: https://help.aliyun.com/zh/model-studio/fun-asr-realtime-websocket-api
     */
    @Serializable
    @SerialName("dashscope_streaming")
    data class DashScopeStreaming(
        override val id: Uuid = Uuid.random(),
        override val name: String = "DashScope Streaming ASR",
        val apiKey: String = "",
        val websocketUrl: String = "wss://dashscope.aliyuncs.com/api-ws/v1/inference",
        val model: String = "qwen-audio-3.1-asr-flash-streaming",
        // zh / en / ... ; If left blank, language_hints will not be issued, and the server will automatically recognize it.
        val language: String = "",
        val sampleRate: Int = 16000,
        // Only qwen-audio-3.1-asr-flash-streaming supports: true to retain dialects, false to transcribe into Mandarin
        val keepDialect: Boolean = false,
    ) : ASRProviderSetting() {
        override fun copyProvider(
            id: Uuid,
            name: String,
        ): ASRProviderSetting {
            return this.copy(
                id = id,
                name = name,
            )
        }
    }

    @Serializable
    @SerialName("volcengine")
    data class Volcengine(
        override val id: Uuid = Uuid.random(),
        override val name: String = "Volcengine ASR",
        val apiKey: String = "",
        val websocketUrl: String = VOLCENGINE_ASR_WEBSOCKET_URL,
        val resourceId: String = "volc.seedasr.sauc.duration",
        val language: String = "",
        val silenceDurationMs: Int = 800,
    ) : ASRProviderSetting() {
        override fun copyProvider(
            id: Uuid,
            name: String,
        ): ASRProviderSetting {
            return this.copy(
                id = id,
                name = name,
            )
        }
    }

    /**
     * Xiaomi MiMo ASR (mimo-v2.5-asr).
     *
     * Unlike OpenAIRealtime / DashScope / Volcengine, MiMo ASR is based on OpenAI compatible
     * HTTP one-time identification interface for chat/completions, not WebSocket streaming interface.
     * The client presses [segmentDurationSec] to segment during recording, converting each PCM segment into WAV and then base64
     
     * {baseUrl}/chat/completions, returns results in choices[0].message.content.
     *
     *Official document: https://platform.xiaomimimo.com/docs/zh-CN/api/audio/Speech-Recognition
     */
    @Serializable
    @SerialName("mimo")
    data class MiMo(
        override val id: Uuid = Uuid.random(),
        override val name: String = "MiMo ASR",
        val apiKey: String = "",
        val baseUrl: String = "https://api.xiaomimimo.com/v1",
        val model: String = "mimo-v2.5-asr",
        // auto | zh | en; If left blank, asr_options will not be issued. The server defaults to auto.
        val language: String = "auto",
        val sampleRate: Int = 16000,
        // Automatically flush the current buffer every few seconds (upload recognition). Set to 0 to disable automatic segmentation,
        // It will only be uploaded as a whole when the user actively stops() (note that MiMo’s raw limit for a single request is about 7.5MB.
        // Approximately 234 seconds at 16kHz/16bit/mono).
        val segmentDurationSec: Int = 30,
    ) : ASRProviderSetting() {
        override fun copyProvider(
            id: Uuid,
            name: String,
        ): ASRProviderSetting {
            return this.copy(
                id = id,
                name = name,
            )
        }
    }

    /**
     * Step ASR (stepaudio-2.5-asr).
     *
     * Similar to MiMo, it is also HTTP one-time submission + multipart upload, but there are two differences:
     * 1) Authentication uses standard `Authorization: Bearer` instead of `api-key` header
     * 2) The server returns in SSE streaming format (text/event-stream), event types include
     *    transcript.text.delta / transcript.text.done / error
     * 3) Directly accept PCM base64, no WAV header encapsulation required
     *
     * The client presses [segmentDurationSec] to cut into segments, and POST to each segment after PCM base64
     * {baseUrl}/v1/audio/asr/sse, streaming receives delta and spells it into partial transcript,
     * When done, append the complete text to completedTranscripts.
     *
     *Official document: https://platform.stepfun.com/docs/zh/api-reference/audio/asr-sse
     */
    @Serializable
    @SerialName("step")
    data class Step(
        override val id: Uuid = Uuid.random(),
        override val name: String = "Step ASR",
        val apiKey: String = "",
        val baseUrl: String = "https://api.stepfun.com",
        val model: String = "stepaudio-2.5-asr",
        // auto | zh | en; If left blank, the language field will not be sent. The server defaults to auto.
        val language: String = "auto",
        val sampleRate: Int = 16000,
        // Automatically flush every few seconds (upload recognition). 0 = only upload as a whole when stop()
        val segmentDurationSec: Int = 30,
        // Inverse Text Normalization: "three hundred" -> "300" etc.
        val enableItn: Boolean = true,
        // Whether to return word-level timestamps (rikkalaw currently does not consume timestamps, and is turned off by default to save tokens)
        val enableTimestamp: Boolean = false,
        // Hot word list to improve the accuracy of recognition of proper nouns/terms
        val hotwords: List<String> = emptyList(),
    ) : ASRProviderSetting() {
        override fun copyProvider(
            id: Uuid,
            name: String,
        ): ASRProviderSetting {
            return this.copy(
                id = id,
                name = name,
            )
        }
    }

    companion object {
        val Types by lazy {
            listOf(
                OpenAIRealtime::class,
                DashScope::class,
                DashScopeStreaming::class,
                Volcengine::class,
                MiMo::class,
                Step::class,
            )
        }
    }
}

const val VOLCENGINE_ASR_WEBSOCKET_URL = "wss://openspeech.bytedance.com/api/v3/sauc/bigmodel_async"
