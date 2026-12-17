package me.rerere.tts.provider

import android.content.Context
import kotlinx.coroutines.flow.Flow
import me.rerere.tts.model.AudioChunk
import me.rerere.tts.model.TTSRequest

interface TTSProvider<T : TTSProviderSetting> {
    fun generateSpeech(
        context: Context,
        providerSetting: T,
        request: TTSRequest
    ): Flow<AudioChunk>

    /**
     
     *
     * Default empty = no injection. Providers that support inline markup override this value directly (hardcoded) in the implementation class.
     * This content will be appended to the system prompt when the text_to_speech tool is enabled.
     *
     * Note (two constraints when writing content):
     * 1. Require AI to only put tags into the text parameter of the text_to_speech tool, and not to appear in the text shown to the user;
     * 2. The mark must be able to survive the cleaning pipeline: avoid `*` `_` and other symbols that will be deleted by stripMarkdown.
     * And the mark should not contain `.,!?…` and other punctuation marks that will be cut off by TextChunker. Prefer square brackets/angle brackets.
     */
    val promptGuidance: String
        get() = ""
}
