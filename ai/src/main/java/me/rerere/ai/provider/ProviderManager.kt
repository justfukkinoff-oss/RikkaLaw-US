package me.rerere.ai.provider

import android.content.Context
import me.rerere.ai.provider.providers.AICoreProvider
import me.rerere.ai.provider.providers.claude.ClaudeProvider
import me.rerere.ai.provider.providers.google.GoogleProvider
import me.rerere.ai.provider.providers.openai.OpenAIProvider
import okhttp3.OkHttpClient

/**
 * Provider manager, responsible for registering and obtaining Provider instances
 */
class ProviderManager(client: OkHttpClient, context: Context) {
    // Store registered Provider instances
    private val providers = mutableMapOf<String, Provider<*>>()

    init {
        // Register the default provider
        registerProvider("openai", OpenAIProvider(client, context))
        registerProvider("google", GoogleProvider(client, context))
        registerProvider("claude", ClaudeProvider(client, context))
        registerProvider("aicore", AICoreProvider(context))
    }

    /**
     * Register Provider instance
     *
     * @param name Provider name
     * @param provider Provider instance
     */
    fun registerProvider(name: String, provider: Provider<*>) {
        providers[name] = provider
    }

    /**
     * Get Provider instance
     *
     * @param name Provider name
     * @return Provider instance, return null if it does not exist
     */
    /**
     * Optional decorator applied to every provider this manager hands out.
     *
     * The app installs one to attach its usage ledger (P2-11c2). It hangs off the raw
     * accessor rather than [getProviderByType] so that both entry points are covered exactly
     * once, and it defaults to null, which returns the registered instances untouched: code
     * that installs nothing keeps the pre-existing behaviour byte for byte.
     */
    var providerDecorator: ((Provider<*>) -> Provider<*>)? = null

    fun getProvider(name: String): Provider<*> {
        val provider = providers[name] ?: throw IllegalArgumentException("Provider not found: $name")
        return providerDecorator?.invoke(provider) ?: provider
    }

    /**
     * Get the corresponding Provider instance according to ProviderSetting
     *
     * @param setting Provider setting
     * @return Provider instance, return null if it does not exist
     */
    fun <T : ProviderSetting> getProviderByType(setting: T): Provider<T> {
        @Suppress("UNCHECKED_CAST")
        return when (setting) {
            is ProviderSetting.OpenAI -> getProvider("openai")
            is ProviderSetting.Google -> getProvider("google")
            is ProviderSetting.Claude -> getProvider("claude")
            is ProviderSetting.AICore -> getProvider("aicore")
            is ProviderSetting.LiteRtLocal -> getProvider("local_litert")
            is ProviderSetting.LlamaCppLocal -> getProvider("local_llamacpp")
            is ProviderSetting.Codex -> getProvider("codex")
            is ProviderSetting.Grok -> getProvider("grok")
            is ProviderSetting.GeminiOAuth -> getProvider("gemini_oauth")
        } as Provider<T>
    }
}
