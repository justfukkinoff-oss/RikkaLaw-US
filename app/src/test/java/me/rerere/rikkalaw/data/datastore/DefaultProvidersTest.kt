package me.rerere.rikkalaw.data.datastore

import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.provider.ModelType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DefaultProvidersTest {
    @Test
    fun `default providers are the legal-build set`() {
        assertEquals(
            listOf("Google Gemini", "Google Gemini (OAuth)", "OpenRouter", "Groq", "NVIDIA NIM", "Cloudflare Workers AI"),
            DEFAULT_PROVIDERS.map { it.name },
        )
        val nvidia = DEFAULT_PROVIDERS.filterIsInstance<ProviderSetting.OpenAI>().single { it.name == "NVIDIA NIM" }
        assertEquals("https://integrate.api.nvidia.com/v1", nvidia.baseUrl)
        assertTrue(nvidia.builtIn)
        assertFalse(DEFAULT_PROVIDERS.any { it.name == "Vercel AI Gateway" })
    }

    @Test
    fun `Cloudflare preset is disabled and has stable embedding choices`() {
        val provider = DEFAULT_PROVIDERS.single { it.id == DEFAULT_CLOUDFLARE_PROVIDER_ID } as ProviderSetting.OpenAI
        assertFalse(provider.enabled)
        assertTrue(provider.builtIn)
        assertTrue(provider.apiKey.isBlank())
        assertEquals(cloudflareWorkersBaseUrl(""), provider.baseUrl)
        assertEquals(
            listOf("@cf/baai/bge-large-en-v1.5", "@cf/qwen/qwen3-embedding-0.6b"),
            provider.models.filter { it.type == ModelType.EMBEDDING }.map { it.modelId },
        )
    }

    @Test
    fun `every default provider is assigned an explicit category`() {
        // Guard for the grouped provider page: a built-in that nobody mapped would silently
        // fall into the "other" bucket, which is reserved for user-added providers.
        val uncategorized = DEFAULT_PROVIDERS.filter { it.category() == ProviderCategory.OTHER }
        assertTrue(
            "uncategorized built-ins: ${uncategorized.map { it.name }}",
            uncategorized.isEmpty(),
        )
    }

    @Test
    fun `every default provider is assigned an explicit category`() {
        // Guard for the grouped provider page: a built-in that nobody mapped would silently
        // fall into the "other" bucket, which is reserved for user-added providers.
        val uncategorized = DEFAULT_PROVIDERS.filter { it.category() == ProviderCategory.OTHER }
        assertTrue(
            "uncategorized built-ins: ${uncategorized.map { it.name }}",
            uncategorized.isEmpty(),
        )
    }
}
