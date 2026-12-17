package me.rerere.rikkalaw.data.datastore

import androidx.annotation.StringRes
import me.rerere.ai.provider.AICORE_PROVIDER_ID
import me.rerere.ai.provider.LLAMACPP_PROVIDER_ID
import me.rerere.ai.provider.LITERT_PROVIDER_ID
import me.rerere.ai.provider.ProviderSetting
import me.rerere.rikkalaw.R
import kotlin.uuid.Uuid

/**
 * Grouping of AI service provider pages. Built-in (pre-configured) service providers are classified according to national model / international / local, and the group titles are displayed on the page.
 * Service providers that users add, import, or copy from the built-in list do not belong to any built-in categories and are collectively classified into [OTHER].
 */
enum class ProviderCategory(@StringRes val titleRes: Int) {
    DOMESTIC(R.string.setting_provider_category_domestic),
    INTERNATIONAL(R.string.setting_provider_category_international),
    LOCAL(R.string.setting_provider_category_local),
    OTHER(R.string.setting_provider_category_other),
}

/**
 * Built-in service provider id -> grouping. id is the stable identification of the built-in service provider
 * (see [DEFAULT_PROVIDERS] and me.rerere.ai.provider.ProviderSetting),
 * The service provider ID added by the user is random. If it cannot be found, it is [ProviderCategory.OTHER].
 *
 * Classification is based on "model/vendor affiliation" rather than "access protocol":
 * - Local: client-side inference (AICore / LiteRT-LM / llama.cpp), not connected to the Internet, no Key required.
 * - Guomo: Domestic manufacturers (including domestic aggregation gateways).
 * - International: Overseas manufacturers and global aggregation gateways.
 */
private val BUILT_IN_PROVIDER_CATEGORY: Map<Uuid, ProviderCategory> = buildMap {
    // Local (end side)
    put(AICORE_PROVIDER_ID, ProviderCategory.LOCAL)
    put(LITERT_PROVIDER_ID, ProviderCategory.LOCAL)
    put(LLAMACPP_PROVIDER_ID, ProviderCategory.LOCAL)

    // National model
    put(Uuid.parse("56a94d29-c88b-41c5-8e09-38a7612d6cf8"), ProviderCategory.DOMESTIC) // silicon based flow
    put(Uuid.parse("f099ad5b-ef03-446d-8e78-7e36787f780b"), ProviderCategory.DOMESTIC) // DeepSeek
    put(Uuid.parse("d6c4d8c6-3f62-4ca9-a6f3-7ade6b15ecc3"), ProviderCategory.DOMESTIC) // dark side of the moon
    put(Uuid.parse("f76cae46-069a-4334-ab8e-224e4979e58c"), ProviderCategory.DOMESTIC) // Alibaba Cloud Bailian
    put(Uuid.parse("3dfd6f9b-f9d9-417f-80c1-ff8d77184191"), ProviderCategory.DOMESTIC) // volcano engine
    put(Uuid.parse("3bc40dc1-b11a-46fa-863b-6306971223be"), ProviderCategory.DOMESTIC) // Zhipu AI open platform
    put(Uuid.parse("f4f8870e-82d3-495b-9b64-d58e508b3b2c"), ProviderCategory.DOMESTIC) // Step stars
    put(Uuid.parse("ef5d149b-8e34-404b-818c-6ec242e5c3c5"), ProviderCategory.DOMESTIC) // Tencent Hunyuan
    put(Uuid.parse("a2bafe83-eaf8-47bf-a8c7-3dd82d89f637"), ProviderCategory.DOMESTIC) // MIMO
    put(Uuid.parse("b4deabea-20fb-4101-a74c-65679c7e4754"), ProviderCategory.DOMESTIC) // MiniMax (anthropic/v1 - minimaxi)
    put(Uuid.parse("b55716c7-e465-4666-a788-4243aab13fb3"), ProviderCategory.DOMESTIC) // MiniMax (anthropic/v1 - minimax.io)
    put(Uuid.parse("da93779f-3956-48cc-82ef-67bb482eaaf7"), ProviderCategory.DOMESTIC) // 302.AI

    // internationality
    put(Uuid.parse("a8d2d463-e8c0-41f2-b89e-f5eb8e716cce"), ProviderCategory.INTERNATIONAL) // RikkaLaw
    put(Uuid.parse("1eeea727-9ee5-4cae-93e6-6fb01a4d051e"), ProviderCategory.INTERNATIONAL) // OpenAI
    put(DEFAULT_CODEX_PROVIDER_ID, ProviderCategory.INTERNATIONAL) // Codex
    put(DEFAULT_GROK_PROVIDER_ID, ProviderCategory.INTERNATIONAL) // Grok
    put(DEFAULT_GEMINI_OAUTH_PROVIDER_ID, ProviderCategory.INTERNATIONAL) // Gemini OAuth
    put(Uuid.parse("6ab18148-c138-4394-a46f-1cd8c8ceaa6d"), ProviderCategory.INTERNATIONAL) // Gemini
    put(Uuid.parse("d5734028-d39b-4d41-9841-fd648d65440e"), ProviderCategory.INTERNATIONAL) // OpenRouter
    put(DEFAULT_GROQ_PROVIDER_ID, ProviderCategory.INTERNATIONAL) // Groq
    put(DEFAULT_NVIDIA_PROVIDER_ID, ProviderCategory.INTERNATIONAL) // NVIDIA NIM
    put(DEFAULT_CLOUDFLARE_PROVIDER_ID, ProviderCategory.INTERNATIONAL) // Cloudflare Workers AI
    put(Uuid.parse("386e0f29-8228-4512-affe-8fd8add82d88"), ProviderCategory.INTERNATIONAL) // Vercel AI Gateway
    put(Uuid.parse("ff3cde7e-0f65-43d7-8fb2-6475c99f5990"), ProviderCategory.INTERNATIONAL) // xAI
}

/** The group to which the service provider belongs; non-built-in (user-created/imported) are always [ProviderCategory.OTHER]. */
fun ProviderSetting.category(): ProviderCategory =
    BUILT_IN_PROVIDER_CATEGORY[id] ?: ProviderCategory.OTHER

/**
 * Upstream sponsored built-in service providers (entries with rebate/promotion links) that have been removed from [DEFAULT_PROVIDERS].
 * New installations will no longer appear; old users will do a one-time cleanup of PreferencesStore (only delete rows that have not been touched).
 */
val REMOVED_SPONSORED_PROVIDER_IDS: Set<Uuid> = setOf(
    Uuid.parse("1b1395ed-b702-4aeb-8bc1-b681c4456953"), // AiHubMix
    Uuid.parse("2a05506f-3a59-450a-a493-33a82bc85a81"), // APIMart
    Uuid.parse("da020a90-f7b3-4c29-b90e-c511a0630630"), // Pony computing power
    Uuid.parse("aecf04fd-cb5c-4582-aed2-e8bf393923fd"), // Caixin AI Gateway
    Uuid.parse("afbc54ad-807e-4455-9594-7d7a546356ad"), // MaruCode
    Uuid.parse("53027b08-1b58-43d5-90ed-29173203e3d8"), // AckAI
    Uuid.parse("4da09554-8844-4cc8-a4a9-fe1b2515e91b"), // UnifyLLM
)
