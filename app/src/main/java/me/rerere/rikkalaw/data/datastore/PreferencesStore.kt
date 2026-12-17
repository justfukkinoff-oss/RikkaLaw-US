package me.rerere.rikkalaw.data.datastore

import android.content.Context
import android.util.Log
import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStore
import androidx.datastore.core.IOException
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import io.pebbletemplates.pebble.PebbleEngine
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Transient
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.decodeFromJsonElement
import me.rerere.ai.core.MessageRole
import me.rerere.ai.core.ReasoningLevel
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.registry.ModelRegistry
import me.rerere.rikkalaw.AppScope
import me.rerere.rikkalaw.data.ai.AssistantResolver
import me.rerere.rikkalaw.data.ai.ContextWindowResolver
import me.rerere.rikkalaw.data.ai.DefaultAssistantPrompt
import me.rerere.rikkalaw.data.ai.mcp.McpServerConfig
import me.rerere.rikkalaw.data.ai.prompts.DEFAULT_LIBRARY_IMAGE_PROMPT
import me.rerere.rikkalaw.data.gemini.DENIED_MODEL_IDS
import me.rerere.rikkalaw.data.ai.prompts.CompressPromptDefaults
import me.rerere.rikkalaw.data.ai.prompts.DEFAULT_COMPRESS_PROMPT
import me.rerere.rikkalaw.data.ai.prompts.DEFAULT_OCR_PROMPT
import me.rerere.rikkalaw.data.ai.prompts.DEFAULT_SUGGESTION_PROMPT
import me.rerere.rikkalaw.data.ai.prompts.DEFAULT_TITLE_PROMPT
import me.rerere.rikkalaw.data.ai.prompts.DEFAULT_TRANSLATION_PROMPT
import me.rerere.rikkalaw.data.ai.prompts.LEARNING_MODE_PROMPT
import me.rerere.asr.ASRProviderSetting
import me.rerere.rikkalaw.data.datastore.migration.PreferenceStoreV1Migration
import me.rerere.rikkalaw.data.datastore.migration.PreferenceStoreV2Migration
import me.rerere.rikkalaw.data.datastore.migration.PreferenceStoreV3Migration
import me.rerere.rikkalaw.data.datastore.migration.PreferenceStoreV4Migration
import me.rerere.rikkalaw.data.datastore.migration.PreferenceStoreV5Migration
import me.rerere.rikkalaw.data.ai.tools.LocalToolOption
import me.rerere.rikkalaw.data.model.Assistant
import me.rerere.rikkalaw.data.model.Avatar
import me.rerere.rikkalaw.data.model.InjectionPosition
import me.rerere.rikkalaw.data.model.Lorebook
import me.rerere.rikkalaw.data.model.PromptInjection
import me.rerere.rikkalaw.data.model.QuickMessage
import me.rerere.rikkalaw.data.model.Tag
import me.rerere.rikkalaw.data.sync.BackupItem
import me.rerere.rikkalaw.data.sync.s3.S3Config
import me.rerere.rikkalaw.data.vector.CloudEmbeddingRules
import me.rerere.rikkalaw.subagent.SubAgentDefaults
import me.rerere.rikkalaw.subagent.SubAgentDispatchProfile
import me.rerere.rikkalaw.ui.theme.CustomTheme
import me.rerere.rikkalaw.ui.theme.PresetThemes
import me.rerere.rikkalaw.runtime.util.JsonInstant
import me.rerere.rikkalaw.runtime.SystemInjections
import me.rerere.rikkalaw.utils.toMutableStateFlow
import me.rerere.search.SearchCommonOptions
import me.rerere.search.SearchServiceOptions
import me.rerere.tts.provider.TTSProviderSetting
import org.koin.core.component.KoinComponent
import org.koin.core.component.get
import java.io.File
import kotlin.time.Duration.Companion.milliseconds
import kotlin.uuid.Uuid

enum class AutoCompactionThresholdMode {
    PERCENT,
    TOKENS,
}

/** Default automatic compaction summary target as a percentage of the active context. */
const val DEFAULT_CONTEXT_COMPACTION_TARGET_PERCENT = 1

/**
 * Bumped when the built-in assistants should receive new capability defaults or the prompt
 * skeleton. [Settings.agentDefaultsVersion] records what an install has already received, so the
 * upgrade is one-shot: a user who later disables memory or replaces the prompt keeps that choice.
 */
private const val CURRENT_AGENT_DEFAULTS_VERSION = 1

private const val TAG = "PreferencesStore"

/**
 * Per-entry tolerant decode for the persisted `providers` list.
 *
 * Why this exists: the providers list is stored in DataStore as a single JSON array of
 * polymorphic [ProviderSetting] entries. A single-shot `decodeFromString<List<ProviderSetting>>`
 * throws on the entire list as soon as one element has an unknown polymorphic discriminator.
 *
 * Concrete trigger that motivated this: the never-shipped Phase-22A scaffolding seeded a
 * `"type":"local_llamacpp"` entry into DEFAULT_PROVIDERS for early test installs. Deleting
 * the `LlamaCppLocal` subclass would otherwise make decode-of-list throw on those entries
 * → user loses ALL their saved providers (API keys, custom models, the lot).
 *
 * Per-entry decode lets surviving entries land while the unknown one is logged and skipped.
 * Keep this even though `local_llamacpp` now ships: it's good hygiene for any future
 * polymorphic schema change (renamed types, removed types, etc).
 */
private fun decodeProvidersTolerant(raw: String): List<ProviderSetting> {
    if (raw.isBlank()) return emptyList()
    val array = runCatching {
        JsonInstant.parseToJsonElement(raw) as? JsonArray
    }.getOrNull() ?: return emptyList()
    return array.mapNotNull { element ->
        try {
            JsonInstant.decodeFromJsonElement<ProviderSetting>(element)
        } catch (e: SerializationException) {
            Log.w(TAG, "Skipping unrecognised provider entry during decode: ${e.message}")
            null
        }
    }
}

/**
 * `models` transform for the GeminiOAuth normalization branch below: de-duplicate by id, then
 * drop any entry whose modelId is in [DENIED_MODEL_IDS].
 *
 * The fetch-side filter in `GeminiProvider.fetchAvailableModels` only stops
 * `gemini-3.1-pro-high` being re-added; a copy already persisted before that filter existed
 * survives the merge in `mergeCodexModels` untouched. This runs on every settings load, so it
 * evicts the stale entry read-side, without a migration or rewriting the persisted JSON.
 */
private fun dropDeniedGeminiOAuthModels(models: List<Model>): List<Model> =
    models.distinctBy { model -> model.id }.filterNot { model -> model.modelId in DENIED_MODEL_IDS }

private const val SETTINGS_STORE_NAME = "settings"

// The maximum number of retries when a read fails
private const val READ_MAX_RETRIES = 3

@Volatile
private var settingsDataStore: DataStore<Preferences>? = null

// In-process singleton, only one DataStore instance can exist for the same file
private val Context.settingsStore: DataStore<Preferences>
    get() = settingsDataStore ?: synchronized(SettingsStore::class) {
        settingsDataStore ?: createSettingsDataStore(applicationContext).also { settingsDataStore = it }
    }

private fun createSettingsDataStore(context: Context): DataStore<Preferences> {
    val file = context.preferencesDataStoreFile(SETTINGS_STORE_NAME)
    return PreferenceDataStoreFactory.create(
        corruptionHandler = ReplaceFileCorruptionHandler { exception ->
            // The file is damaged and cannot be parsed. Please keep a copy of the original file for troubleshooting/rescue, and then rebuild it to be empty.
            Log.e(TAG, "Settings datastore corrupted, resetting", exception)
            runCatching {
                file.copyTo(File(file.parentFile, "${file.name}.corrupt-${System.currentTimeMillis()}"))
            }.onFailure {
                Log.e(TAG, "Failed to backup corrupted settings file", it)
            }
            emptyPreferences()
        },
        migrations = listOf(
            PreferenceStoreV1Migration(),
            PreferenceStoreV2Migration(),
            PreferenceStoreV3Migration(),
            PreferenceStoreV4Migration(),
            PreferenceStoreV5Migration(),
        ),
        produceFile = { file },
    )
}

class SettingsStore(
    context: Context,
    private val scope: AppScope,
) : KoinComponent {
    companion object {
        // version number
        val VERSION = intPreferencesKey("data_version")

        // UI settings
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val THEME_ID = stringPreferencesKey("theme_id")
        val CUSTOM_THEMES = stringPreferencesKey("custom_themes")
        val DISPLAY_SETTING = stringPreferencesKey("display_setting")
        val NETWORK_SETTING = stringPreferencesKey("network_setting")
        val DEVELOPER_MODE = booleanPreferencesKey("developer_mode")

        // Model selection
        val FAVORITE_MODELS = stringPreferencesKey("favorite_models")
        val SELECT_MODEL = stringPreferencesKey("chat_model")
        val FAST_MODEL = stringPreferencesKey("fast_model")
        val FAST_MODEL_REASONING_LEVEL = stringPreferencesKey("fast_model_reasoning_level")
        val TRANSLATE_MODEL = stringPreferencesKey("translate_model")
        val ENABLE_SUGGESTION = booleanPreferencesKey("enable_suggestion")
        val ERROR_CARD_AUTO_DISMISS = booleanPreferencesKey("error_card_auto_dismiss")
        val IMAGE_GENERATION_MODEL = stringPreferencesKey("image_generation_model")
        val VIDEO_GENERATION_MODEL = stringPreferencesKey("video_generation_model")
        val TITLE_PROMPT = stringPreferencesKey("title_prompt")
        val TRANSLATION_PROMPT = stringPreferencesKey("translation_prompt")
        val TRANSLATE_THINKING_BUDGET = intPreferencesKey("translate_thinking_budget")
        val SUGGESTION_PROMPT = stringPreferencesKey("suggestion_prompt")
        val OCR_MODEL = stringPreferencesKey("ocr_model")
        val EMBEDDING_MODEL = stringPreferencesKey("legal_embedding_model")
        val RERANK_MODEL = stringPreferencesKey("legal_rerank_model")
        val INDEX_UPLOADS = booleanPreferencesKey("legal_index_uploads")
        val OCR_PROMPT = stringPreferencesKey("ocr_prompt")
        /**
         * RikkaLaw - which installed GGUF the vector index embeds with. A file name inside
         * `local-models/llamacpp`, because that is what the local-model page writes: the ordinary
         * install flow is the only download UI this needs.
         *
         * Empty means "pick automatically" - the first installed file from
         * me.rerere.llamacpp.LlamaCppEmbeddingCatalog, so installing the recommended model is
         * enough to turn semantic search on. See EmbeddingModelRules.
         */
        val EMBEDDING_MODEL_FILE = stringPreferencesKey("embedding_model_file")
        val EMBEDDING_BACKEND = stringPreferencesKey("embedding_backend")
        val EMBEDDING_CLOUD_MODEL = stringPreferencesKey("embedding_cloud_model")
        val LIBRARY_IMAGE_SUMMARY = booleanPreferencesKey("library_image_summary")
        val LIBRARY_IMAGE_PROMPT = stringPreferencesKey("library_image_prompt")
        val EMBEDDING_NATIVE_IMAGES = booleanPreferencesKey("embedding_native_images")
        val EMBEDDING_USE_GPU = booleanPreferencesKey("embedding_use_gpu")
        val EMBEDDING_SIGNATURE = intPreferencesKey("embedding_signature")
        val COMPRESS_MODEL = stringPreferencesKey("compress_model")
        val COMPRESS_PROMPT = stringPreferencesKey("compress_prompt")
        val ENABLE_AUTO_COMPACTION = booleanPreferencesKey("enable_auto_compaction")
        val ENABLE_FACT_EXTRACTION = booleanPreferencesKey("enable_fact_extraction")
        /**
         * Ids of the built-in prompt packs ([SystemInjections]) sent on every request. Defaults to
         * every pack; an explicit empty set means "user turned the app layer off", which is why
         * the read path distinguishes a missing key from an empty one.
         */
        val ENABLED_SYSTEM_INJECTIONS = stringPreferencesKey("enabled_system_injections")
        /** Whether the model may start a workbench mission from a normal conversation. */
        val ALLOW_MODEL_MISSION_CREATION = booleanPreferencesKey("allow_model_mission_creation")
        /**
         * Batch 4 — whether a mission's execution conversation also shows up in the chat drawer.
         * Default false: the transcript is the mission's own workspace, not a chat the user started.
         */
        val SHOW_MISSION_CONVERSATIONS = booleanPreferencesKey("show_mission_conversations")
        /** One-shot marker for the capability/prompt upgrade applied to built-in assistants. */
        val AGENT_DEFAULTS_VERSION = intPreferencesKey("agent_defaults_version")
        val AUTO_COMPACTION_THRESHOLD_MODE = stringPreferencesKey("auto_compaction_threshold_mode")
        val AUTO_COMPACTION_THRESHOLD_PERCENT = intPreferencesKey("auto_compaction_threshold_percent")
        val AUTO_COMPACTION_THRESHOLD_TOKENS_K = intPreferencesKey("auto_compaction_threshold_tokens_k")
        val AUTO_COMPACTION_KEEP_RECENT_TOOL_CALLS = intPreferencesKey("auto_compaction_keep_recent_tool_calls")
        val CONTEXT_COMPACTION_TARGET_TOKENS_K = intPreferencesKey("context_compaction_target_tokens_k")
        val RESPONSE_STREAM_MAX_RETRIES = intPreferencesKey("response_stream_max_retries")

        // provider
        val PROVIDERS = stringPreferencesKey("providers")
        // IDs of built-in providers the user explicitly deleted; the re-seed pass
        // skips these so deletions are sticky across app restarts.
        val DELETED_BUILTIN_PROVIDER_IDS = stringPreferencesKey("deleted_builtin_provider_ids")
        // Names of bundled skills the user explicitly deleted; the seed pass skips these
        // (see Settings.deletedBundledSkills). Missing key -> emptySet(), no migration.
        val DELETED_BUNDLED_SKILLS = stringPreferencesKey("deleted_bundled_skills")
        val SKILL_GROUPS = stringPreferencesKey("skill_groups")

        // assistant
        val SELECT_ASSISTANT = stringPreferencesKey("select_assistant")
        val ASSISTANTS = stringPreferencesKey("assistants")
        val ASSISTANT_TAGS = stringPreferencesKey("assistant_tags")
         // These two fields previously only existed in the `Settings` data class, and did not have corresponding keys, so they did not enter the key-by-key read and write pipeline:
        // The value only lives in the memory snapshot of settingsFlow. It takes effect in this process and returns to the default value after restart/upgrade.
        // (The sub-agent folder shows "Not classified"; the default skill seeding flag is reset to zero). By
        // SettingsPersistenceCoverageTest maintains this invariant.
        val SUB_AGENT_ARCHIVE_FOLDERS = stringPreferencesKey("sub_agent_archive_folders")
        val AUTO_ENABLED_DEFAULT_SKILLS = stringPreferencesKey("auto_enabled_default_skills")
        /**
         * Global (all-assistants) ceiling on concurrently running sub-agents. Stored as its own
         * top-level preference, so it needs the same three-place wiring as every other Settings
         * field: this key, the write in [persistSettings], and the read when [Settings] is rebuilt.
         */
        val SUB_AGENT_GLOBAL_CONCURRENCY_CAP = intPreferencesKey("sub_agent_global_concurrency_cap")
        val SUB_AGENT_DISPATCH_PROFILE = stringPreferencesKey("sub_agent_dispatch_profile")

        // search
        val SEARCH_SERVICES = stringPreferencesKey("search_services")
        val SEARCH_COMMON = stringPreferencesKey("search_common")
        val SEARCH_SELECTED = intPreferencesKey("search_selected")
        val ENABLE_WEB_FETCH_TOOLS = booleanPreferencesKey("enable_web_fetch_tools")
        val ENABLE_AUTO_RECALL = booleanPreferencesKey("enable_auto_recall")
        val PARSE_TEXT_TOOL_CALLS = booleanPreferencesKey("parse_text_tool_calls")

        // MCP
        val MCP_SERVERS = stringPreferencesKey("mcp_servers")

        // WebDAV
        val WEBDAV_CONFIG = stringPreferencesKey("webdav_config")

        // S3
        val S3_CONFIG = stringPreferencesKey("s3_config")

        // TTS
        val TTS_PROVIDERS = stringPreferencesKey("tts_providers")
        val SELECTED_TTS_PROVIDER = stringPreferencesKey("selected_tts_provider")
        val DEFAULT_TTS_PLAYBACK_SPEED = floatPreferencesKey("default_tts_playback_speed")

        // ASR
        val ASR_PROVIDERS = stringPreferencesKey("asr_providers")
        val SELECTED_ASR_PROVIDER = stringPreferencesKey("selected_asr_provider")

        // Web Server
        val WEB_SERVER_ENABLED = booleanPreferencesKey("web_server_enabled")
        val WEB_SERVER_PORT = intPreferencesKey("web_server_port")
        val WEB_SERVER_JWT_ENABLED = booleanPreferencesKey("web_server_jwt_enabled")
        val WEB_SERVER_ACCESS_PASSWORD = stringPreferencesKey("web_server_access_password")
        val WEB_SERVER_LOCALHOST_ONLY = booleanPreferencesKey("web_server_localhost_only")

        // Floating ball (always-available quick chat)
        val FLOATING_BALL_ENABLED = booleanPreferencesKey("floating_ball_enabled")
        val FLOATING_BALL_IDLE_SECONDS = intPreferencesKey("floating_ball_idle_seconds")
        val FLOATING_BALL_HIDDEN_ALPHA = intPreferencesKey("floating_ball_hidden_alpha")
        // Empty string = follow the app theme; otherwise an ARGB int as text.
        val FLOATING_BALL_COLOR = stringPreferencesKey("floating_ball_color")
        // Absolute path to a user-picked ball image inside the app's files dir; empty = default glyph.
        val FLOATING_BALL_ICON_PATH = stringPreferencesKey("floating_ball_icon_path")
        val FLOATING_BALL_STYLE = stringPreferencesKey("floating_ball_style")
        val FLOATING_BALL_TUCK_STYLE = stringPreferencesKey("floating_ball_tuck_style")

        // AI logging
        val AI_LOG_LEVEL = stringPreferencesKey("ai_log_level")

        // Prompt word injection
        val MODE_INJECTIONS = stringPreferencesKey("mode_injections")
        val LOREBOOKS = stringPreferencesKey("lorebooks")
        val QUICK_MESSAGES = stringPreferencesKey("quick_messages")

        // Backup reminder
        val BACKUP_REMINDER_CONFIG = stringPreferencesKey("backup_reminder_config")

        // statistics
        val LAUNCH_COUNT = intPreferencesKey("launch_count")

        // Uses the same DataStore singleton without starting settings flows or requiring Koin.
        internal suspend fun restoreBeforeInitialization(context: Context, settings: Settings) {
            require(!settings.init) { "Cannot restore uninitialized settings" }
            persistSettings(context.settingsStore, settings)
        }

        private suspend fun persistSettings(dataStore: DataStore<Preferences>, settings: Settings) {
            dataStore.edit { preferences ->
                preferences[DYNAMIC_COLOR] = settings.dynamicColor
                preferences[THEME_ID] = settings.themeId
                preferences[CUSTOM_THEMES] = JsonInstant.encodeToString(settings.customThemes)
                preferences[DEVELOPER_MODE] = settings.developerMode
                preferences[DISPLAY_SETTING] = JsonInstant.encodeToString(
                    settings.displaySetting.copy(
                        pasteLongTextThreshold = settings.displaySetting.pasteLongTextThreshold.coerceIn(100, 10000)
                    )
                )
                preferences[NETWORK_SETTING] = JsonInstant.encodeToString(settings.networkSetting)

                preferences[FAVORITE_MODELS] = JsonInstant.encodeToString(settings.favoriteModels)
                preferences[SELECT_MODEL] = settings.chatModelId.toString()
                preferences[FAST_MODEL] = settings.fastModelId.toString()
                preferences[FAST_MODEL_REASONING_LEVEL] = settings.fastModelReasoningLevel.name
                preferences[TRANSLATE_MODEL] = settings.translateModeId.toString()
                preferences[ENABLE_SUGGESTION] = settings.enableSuggestion
                preferences[ERROR_CARD_AUTO_DISMISS] = settings.errorCardAutoDismiss
                preferences[IMAGE_GENERATION_MODEL] = settings.imageGenerationModelId.toString()
                preferences[VIDEO_GENERATION_MODEL] = settings.videoGenerationModelId.toString()
                preferences[TITLE_PROMPT] = settings.titlePrompt
                preferences[TRANSLATION_PROMPT] = settings.translatePrompt
                preferences[TRANSLATE_THINKING_BUDGET] = settings.translateThinkingBudget
                preferences[SUGGESTION_PROMPT] = settings.suggestionPrompt
                preferences[OCR_MODEL] = settings.ocrModelId.toString()
                preferences[EMBEDDING_MODEL] = settings.embeddingModelId.toString()
                preferences[RERANK_MODEL] = settings.rerankModelId.toString()
                preferences[INDEX_UPLOADS] = settings.indexUploads
                preferences[OCR_PROMPT] = settings.ocrPrompt
                preferences[EMBEDDING_MODEL_FILE] = settings.embeddingModelFile
                preferences[EMBEDDING_BACKEND] = settings.embeddingBackend
                preferences[EMBEDDING_CLOUD_MODEL] = settings.embeddingCloudModel
                preferences[LIBRARY_IMAGE_SUMMARY] = settings.libraryImageSummary
                preferences[LIBRARY_IMAGE_PROMPT] = settings.libraryImagePrompt
                preferences[EMBEDDING_NATIVE_IMAGES] = settings.embeddingNativeImages
                // Tri-state: absent means "not chosen", which is what lets the default follow the
                // model. `remove` rather than writing a value, so "never touched" survives a
                // restart - the whole point of a default that is not a constant.
                settings.embeddingUseGpu
                    ?.let { preferences[EMBEDDING_USE_GPU] = it }
                    ?: preferences.remove(EMBEDDING_USE_GPU)
                preferences[EMBEDDING_SIGNATURE] = settings.embeddingSignature
                preferences[COMPRESS_MODEL] = settings.compressModelId.toString()
                preferences[COMPRESS_PROMPT] = settings.compressPrompt
                preferences[ENABLE_AUTO_COMPACTION] = settings.enableAutoCompaction
                preferences[ENABLE_FACT_EXTRACTION] = settings.enableFactExtraction
                preferences[ENABLED_SYSTEM_INJECTIONS] =
                    JsonInstant.encodeToString(settings.enabledSystemInjections)
                preferences[ALLOW_MODEL_MISSION_CREATION] = settings.allowModelMissionCreation
                preferences[SHOW_MISSION_CONVERSATIONS] = settings.showMissionConversations
                preferences[AGENT_DEFAULTS_VERSION] = settings.agentDefaultsVersion
                preferences[AUTO_COMPACTION_THRESHOLD_MODE] = settings.autoCompactionThresholdMode.name
                preferences[AUTO_COMPACTION_THRESHOLD_PERCENT] =
                    settings.autoCompactionThresholdPercent.coerceIn(5, 95)
                preferences[AUTO_COMPACTION_THRESHOLD_TOKENS_K] =
                    settings.autoCompactionThresholdTokensK.coerceIn(1, Int.MAX_VALUE / 1_000)
                preferences[AUTO_COMPACTION_KEEP_RECENT_TOOL_CALLS] =
                    settings.autoCompactionKeepRecentToolCalls.coerceIn(0, 1_000)
                settings.contextCompactionTargetTokensK?.let { targetTokensK ->
                    preferences[CONTEXT_COMPACTION_TARGET_TOKENS_K] =
                        targetTokensK.coerceIn(1, Int.MAX_VALUE / 1_000)
                } ?: preferences.remove(CONTEXT_COMPACTION_TARGET_TOKENS_K)
                preferences[RESPONSE_STREAM_MAX_RETRIES] = settings.responseStreamMaxRetries.coerceIn(0, 10)

                preferences[PROVIDERS] = JsonInstant.encodeToString(settings.providers)
                preferences[DELETED_BUILTIN_PROVIDER_IDS] = JsonInstant.encodeToString(
                    settings.deletedBuiltInProviderIds.map { it.toString() }.toSet()
                )
                preferences[DELETED_BUNDLED_SKILLS] = JsonInstant.encodeToString(settings.deletedBundledSkills)
                preferences[SKILL_GROUPS] = JsonInstant.encodeToString(settings.skillGroups)

                preferences[ASSISTANTS] = JsonInstant.encodeToString(settings.assistants)
                preferences[SELECT_ASSISTANT] = settings.assistantId.toString()
                preferences[ASSISTANT_TAGS] = JsonInstant.encodeToString(settings.assistantTags)
                preferences[SUB_AGENT_ARCHIVE_FOLDERS] =
                    JsonInstant.encodeToString(settings.subAgentArchiveFolders)
                preferences[AUTO_ENABLED_DEFAULT_SKILLS] =
                    JsonInstant.encodeToString(settings.autoEnabledDefaultSkills)
                preferences[SUB_AGENT_GLOBAL_CONCURRENCY_CAP] =
                    settings.subAgentGlobalConcurrencyCap.coerceIn(
                        SubAgentDefaults.MIN_GLOBAL_CONCURRENCY_CAP,
                        SubAgentDefaults.MAX_GLOBAL_CONCURRENCY_CAP,
                    )
                preferences[SUB_AGENT_DISPATCH_PROFILE] =
                    settings.subAgentDispatchProfile.name

                preferences[SEARCH_SERVICES] = JsonInstant.encodeToString(settings.searchServices)
                preferences[SEARCH_COMMON] = JsonInstant.encodeToString(settings.searchCommonOptions)
                // maxOf(0, size - 1) guards the empty-list case: a persisted "[]" for
                // search_services leaves searchServices empty (the ?: default only fires on a
                // missing key, not on an empty array), and coerceIn(0, -1) throws
                // IllegalArgumentException because min > max, crashing every settings write.
                preferences[SEARCH_SELECTED] =
                    settings.searchServiceSelected.coerceIn(0, maxOf(0, settings.searchServices.size - 1))
                preferences[ENABLE_WEB_FETCH_TOOLS] = settings.enableWebFetchTools
                preferences[ENABLE_AUTO_RECALL] = settings.enableAutoRecall
                preferences[PARSE_TEXT_TOOL_CALLS] = settings.parseTextToolCalls

                preferences[MCP_SERVERS] = JsonInstant.encodeToString(settings.mcpServers)
                preferences[WEBDAV_CONFIG] = JsonInstant.encodeToString(settings.webDavConfig)
                preferences[S3_CONFIG] = JsonInstant.encodeToString(settings.s3Config)
                preferences[TTS_PROVIDERS] = JsonInstant.encodeToString(settings.ttsProviders)
                settings.selectedTTSProviderId?.let {
                    preferences[SELECTED_TTS_PROVIDER] = it.toString()
                } ?: preferences.remove(SELECTED_TTS_PROVIDER)
                preferences[DEFAULT_TTS_PLAYBACK_SPEED] = settings.defaultTTSPlaybackSpeed.coerceIn(0.5f, 2.0f)
                preferences[ASR_PROVIDERS] = JsonInstant.encodeToString(settings.asrProviders)
                settings.selectedASRProviderId?.let {
                    preferences[SELECTED_ASR_PROVIDER] = it.toString()
                } ?: preferences.remove(SELECTED_ASR_PROVIDER)
                preferences[MODE_INJECTIONS] = JsonInstant.encodeToString(settings.modeInjections)
                preferences[LOREBOOKS] = JsonInstant.encodeToString(settings.lorebooks)
                preferences[QUICK_MESSAGES] = JsonInstant.encodeToString(settings.quickMessages)
                preferences[WEB_SERVER_ENABLED] = settings.webServerEnabled
                preferences[WEB_SERVER_PORT] = settings.webServerPort
                preferences[WEB_SERVER_JWT_ENABLED] = settings.webServerJwtEnabled
                preferences[WEB_SERVER_ACCESS_PASSWORD] = settings.webServerAccessPassword
                preferences[WEB_SERVER_LOCALHOST_ONLY] = settings.webServerLocalhostOnly
                preferences[FLOATING_BALL_ENABLED] = settings.floatingBallEnabled
                preferences[FLOATING_BALL_IDLE_SECONDS] = settings.floatingBallIdleSeconds.coerceIn(0, 60)
                preferences[FLOATING_BALL_HIDDEN_ALPHA] = settings.floatingBallHiddenAlpha.coerceIn(10, 100)
                preferences[FLOATING_BALL_COLOR] = settings.floatingBallColor?.toString() ?: ""
                preferences[FLOATING_BALL_ICON_PATH] = settings.floatingBallIconPath
                preferences[FLOATING_BALL_STYLE] = settings.floatingBallStyle.key
                preferences[FLOATING_BALL_TUCK_STYLE] = settings.floatingBallTuckStyle.key
                preferences[AI_LOG_LEVEL] = settings.aiLogLevel.preferenceName
                preferences[BACKUP_REMINDER_CONFIG] = JsonInstant.encodeToString(settings.backupReminderConfig)
                preferences[LAUNCH_COUNT] = settings.launchCount
            }
        }
    }

    private val dataStore = context.settingsStore

    // When reading fails, you must not fall back to an empty configuration, otherwise the default value will be written back as user data, overwriting all settings.
    // Occasional IO errors are retried, and if they still fail, they are thrown upward (file corruption is handled by corruptionHandler)
    /** Restores built-in providers/assistants/TTS defaults (same pass the disk flow applies). */
    private fun normalizeDefaults(it: Settings): Settings = run {
            val deletedDefaultIds = it.deletedBuiltInProviderIds
            var providers = it.providers.ifEmpty {
                DEFAULT_PROVIDERS.filter { p -> p.id !in deletedDefaultIds }
            }.toMutableList()
            // One-shot cleanup (2026-10): the upstream-sponsored built-in providers carrying
            // affiliate links (AiHubMix / APIMart / Xiaoma Hashrate / Caixiang AI Gateway / MaruCode / AckAI /
            // UnifyLLM) are no longer shipped in DEFAULT_PROVIDERS. Fresh installs never seed
            // them; existing installs already have them, so drop only the rows the user never
            // touched (still disabled, no API key, no models) and leave a configured one be.
            providers.removeAll { provider ->
                provider.builtIn &&
                    provider.id in REMOVED_SPONSORED_PROVIDER_IDS &&
                    !provider.enabled &&
                    provider.models.isEmpty() &&
                    when (provider) {
                        is ProviderSetting.OpenAI -> provider.apiKey.isBlank()
                        is ProviderSetting.Google -> provider.apiKey.isBlank()
                        is ProviderSetting.Claude -> provider.apiKey.isBlank()
                        else -> true
                    }
            }
            // For existing installs that pre-date the on-device AICore provider being
            // promoted to first-place, hoist it to the top so the user does not have to
            // scroll past every legacy aggregator to find it.
            val aicoreIndex = providers.indexOfFirst { it is ProviderSetting.AICore }
            if (aicoreIndex > 0) {
                val aicoreRow = providers.removeAt(aicoreIndex)
                providers.add(0, aicoreRow)
            }
            DEFAULT_PROVIDERS.forEach { defaultProvider ->
                if (defaultProvider.id in deletedDefaultIds) return@forEach
                if (providers.none { it.id == defaultProvider.id }) {
                    // On-device built-in providers (AICore, LiteRT) are pinned to the top of
                    // the list in the order they appear in DEFAULT_PROVIDERS. Remote provider
                    // defaults continue to append at the end so existing users see no
                    // reordering of their configured remote providers.
                    when (defaultProvider) {
                        is ProviderSetting.AICore -> providers.add(0, defaultProvider.copyProvider())
                        is ProviderSetting.LiteRtLocal -> {
                            // Insert right after AICore, or at 0 if AICore is absent.
                            // indexOfFirst returns -1 when absent; -1 + 1 = 0, so insert at 0.
                            val insertAt = providers.indexOfFirst { it is ProviderSetting.AICore } + 1
                            providers.add(insertAt, defaultProvider.copyProvider())
                        }
                        is ProviderSetting.LlamaCppLocal -> {
                            // Insert right after LiteRtLocal, so it groups with the other
                            // on-device provider instead of appending after every remote
                            // provider below. Falls back to right after AICore, or 0, if
                            // LiteRtLocal is absent - same absent-index fallback as above.
                            val insertAt = providers.indexOfFirst { it is ProviderSetting.LiteRtLocal }
                                .let { if (it >= 0) it + 1 else providers.indexOfFirst { p -> p is ProviderSetting.AICore } + 1 }
                            providers.add(insertAt, defaultProvider.copyProvider())
                        }
                        else -> providers.add(defaultProvider.copyProvider())
                    }
                }
            }
            providers = providers.map { provider ->
                val defaultProvider = DEFAULT_PROVIDERS.find { it.id == provider.id }
                if (defaultProvider != null) {
                    provider.copyProvider(
                        builtIn = defaultProvider.builtIn,
                        description = defaultProvider.description,
                        shortDescription = defaultProvider.shortDescription,
                    )
                } else provider
            }.toMutableList()
            var assistants = it.assistants.ifEmpty { DEFAULT_ASSISTANTS }.toMutableList()
            DEFAULT_ASSISTANTS.forEach { defaultAssistant ->
                if (assistants.none { it.id == defaultAssistant.id }) {
                    assistants.add(defaultAssistant.copy())
                }
            }
            // One-shot upgrade for existing installs that pre-date the agent-core auto-load:
            // if a default-IDed assistant has an empty enabledSkills, treat it as fresh and
            // pin agent-core. Users who deliberately added other skills are untouched.
            assistants = assistants.map { assistant ->
                val isDefault = DEFAULT_ASSISTANTS.any { it.id == assistant.id }
                if (isDefault && assistant.enabledSkills.isEmpty()) {
                    assistant.copy(enabledSkills = setOf("agent-core"))
                } else assistant
            }.toMutableList()
            // One-shot additive enable for newly-bundled default-on skills. Each name is added
            // to every default assistant exactly once, tracked in autoEnabledDefaultSkills, so a
            // user who later disables one is not re-opted-in on the next launch. A brand-new
            // skill cannot have been deliberately disabled before it shipped, so the first add is
            // always safe.
            val skillsToSeed = DEFAULT_AUTO_ENABLED_SKILLS - it.autoEnabledDefaultSkills
            if (skillsToSeed.isNotEmpty()) {
                assistants = assistants.map { assistant ->
                    if (DEFAULT_ASSISTANTS.any { d -> d.id == assistant.id }) {
                        assistant.copy(enabledSkills = assistant.enabledSkills + skillsToSeed)
                    } else assistant
                }.toMutableList()
            }
            val newAutoEnabled = it.autoEnabledDefaultSkills + DEFAULT_AUTO_ENABLED_SKILLS
            // One-shot capability defaults for the built-in assistants. The app's original
            // defaults were "everything off", which made every new install a configuration
            // project: memory, recent-chat reference, model-initiated compaction and sub-agent
            // context refs all had to be discovered. They are on for built-ins once, then the
            // user's own choices win (the version marker records that the upgrade happened).
            val needsAgentDefaults = it.agentDefaultsVersion < CURRENT_AGENT_DEFAULTS_VERSION
            if (needsAgentDefaults) {
                assistants = assistants.map { assistant ->
                    if (DEFAULT_ASSISTANTS.any { default -> default.id == assistant.id }) {
                        assistant.copy(
                            systemPrompt = DefaultAssistantPrompt.upgrade(assistant.systemPrompt),
                            enableMemory = true,
                            enableRecentChatsReference = true,
                            enableCompactContextTool = true,
                            enableSubAgentContextRefs = true,
                        )
                    } else assistant
                }.toMutableList()
            }
            val ttsProviders = it.ttsProviders.ifEmpty { DEFAULT_TTS_PROVIDERS }.toMutableList()
            DEFAULT_TTS_PROVIDERS.forEach { defaultTTSProvider ->
                if (ttsProviders.none { provider -> provider.id == defaultTTSProvider.id }) {
                    ttsProviders.add(defaultTTSProvider.copyProvider())
                }
            }
            it.copy(
                providers = providers,
                assistants = assistants,
                autoEnabledDefaultSkills = newAutoEnabled,
                ttsProviders = ttsProviders,
                enableAutoCompaction = if (needsAgentDefaults) true else it.enableAutoCompaction,
                agentDefaultsVersion = if (needsAgentDefaults) {
                    CURRENT_AGENT_DEFAULTS_VERSION
                } else {
                    it.agentDefaultsVersion
                },
            )
    }

    /** De-duplicates and drops dangling references (same pass the disk flow applies). */
    private fun normalizeReferences(settings: Settings): Settings = run {
            // Remove duplicates and clean up invalid references
            val validMcpServerIds = settings.mcpServers.map { it.id }.toSet()
            val validModeInjectionIds = settings.modeInjections.map { it.id }.toSet()
            val validLorebookIds = settings.lorebooks.map { it.id }.toSet()
            val validQuickMessageIds = settings.quickMessages.map { it.id }.toSet()
            val asrProviders = settings.asrProviders.distinctBy { it.id }
            settings.copy(
                providers = settings.providers.distinctBy { it.id }.map { provider ->
                    when (provider) {
                        is ProviderSetting.OpenAI -> provider.copy(
                            models = provider.models.distinctBy { model -> model.id }
                        )

                        is ProviderSetting.Google -> provider.copy(
                            models = provider.models.distinctBy { model -> model.id }
                        )

                        is ProviderSetting.Claude -> provider.copy(
                            models = provider.models.distinctBy { model -> model.id }
                        )

                        is ProviderSetting.AICore -> provider.copy(
                            models = provider.models.distinctBy { model -> model.id }
                        )

                        is ProviderSetting.LiteRtLocal -> provider.copy(
                            models = provider.models.distinctBy { model -> model.id }
                        )

                        is ProviderSetting.LlamaCppLocal -> provider.copy(
                            models = provider.models.distinctBy { model -> model.id }
                        )

                        is ProviderSetting.Codex -> provider.copy(
                            models = provider.models.distinctBy { model -> model.id }
                        )

                        is ProviderSetting.Grok -> provider.copy(
                            models = provider.models.distinctBy { model -> model.id }
                        )

                        is ProviderSetting.GeminiOAuth -> provider.copy(
                            models = dropDeniedGeminiOAuthModels(provider.models)
                        )
                    }
                },
                assistants = settings.assistants.distinctBy { it.id }.map { assistant ->
                    assistant.copy(
                        // Filter out non-existent MCP server IDs
                        mcpServers = assistant.mcpServers.filter { serverId ->
                            serverId in validMcpServerIds
                        }.toSet(),
                        // Filter out non-existent schema injection IDs
                        modeInjectionIds = assistant.modeInjectionIds.filter { id ->
                            id in validModeInjectionIds
                        }.toSet(),
                        // Filter out non-existent Lorebook IDs
                        lorebookIds = assistant.lorebookIds.filter { id ->
                            id in validLorebookIds
                        }.toSet(),
                        // Filter out non-existent quick message IDs
                        quickMessageIds = assistant.quickMessageIds.filter { id ->
                            id in validQuickMessageIds
                        }.toSet()
                    )
                },
                ttsProviders = settings.ttsProviders.distinctBy { it.id },
                asrProviders = asrProviders,
                selectedASRProviderId = settings.selectedASRProviderId
                    ?.takeIf { id -> asrProviders.any { provider -> provider.id == id } }
                    ?: asrProviders.firstOrNull()?.id,
                favoriteModels = settings.favoriteModels.filter { uuid ->
                    settings.providers.flatMap { it.models }.any { it.id == uuid }
                },
                modeInjections = settings.modeInjections.distinctBy { it.id },
                lorebooks = settings.lorebooks.distinctBy { it.id },
                quickMessages = settings.quickMessages.distinctBy { it.id },
            )
    }

    /** The in-memory equivalent of reading [settings] back through [settingsFlowRaw]. */
    private fun normalize(settings: Settings): Settings = normalizeReferences(normalizeDefaults(settings))

    val settingsFlowRaw = dataStore.data
        .retryWhen { cause, attempt ->
            val shouldRetry = cause is IOException && cause !is CorruptionException && attempt < READ_MAX_RETRIES
            if (shouldRetry) {
                Log.w(TAG, "Failed to read settings, retrying (${attempt + 1}/$READ_MAX_RETRIES)", cause)
                delay((100L shl attempt.toInt()).milliseconds)
            }
            shouldRetry
        }.map { preferences ->
            Settings(
                favoriteModels = preferences[FAVORITE_MODELS]?.let { raw ->
                    runCatching { JsonInstant.decodeFromString<List<Uuid>>(raw) }.getOrElse {
                        Log.w(TAG, "Failed to decode favoriteModels, using default", it)
                        emptyList()
                    }
                } ?: emptyList(),
                chatModelId = preferences[SELECT_MODEL]?.let { runCatching { Uuid.parse(it) }.getOrNull() }
                    ?: DEFAULT_AUTO_MODEL_ID,
                fastModelId = preferences[FAST_MODEL]?.let { runCatching { Uuid.parse(it) }.getOrNull() }
                    ?: DEFAULT_AUTO_MODEL_ID,
                fastModelReasoningLevel = preferences[FAST_MODEL_REASONING_LEVEL]
                    ?.let { value -> ReasoningLevel.entries.find { it.name == value } }
                    ?: ReasoningLevel.AUTO,
                translateModeId = preferences[TRANSLATE_MODEL]?.let { runCatching { Uuid.parse(it) }.getOrNull() }
                    ?: DEFAULT_AUTO_MODEL_ID,
                enableSuggestion = preferences[ENABLE_SUGGESTION] != false,
                errorCardAutoDismiss = preferences[ERROR_CARD_AUTO_DISMISS] == true,
                imageGenerationModelId = preferences[IMAGE_GENERATION_MODEL]?.let { runCatching { Uuid.parse(it) }.getOrNull() } ?: Uuid.random(),
                videoGenerationModelId = preferences[VIDEO_GENERATION_MODEL]?.let { runCatching { Uuid.parse(it) }.getOrNull() } ?: Uuid.random(),
                titlePrompt = preferences[TITLE_PROMPT] ?: DEFAULT_TITLE_PROMPT,
                translatePrompt = preferences[TRANSLATION_PROMPT] ?: DEFAULT_TRANSLATION_PROMPT,
                translateThinkingBudget = preferences[TRANSLATE_THINKING_BUDGET] ?: 0,
                suggestionPrompt = preferences[SUGGESTION_PROMPT] ?: DEFAULT_SUGGESTION_PROMPT,
                ocrModelId = preferences[OCR_MODEL]?.let { runCatching { Uuid.parse(it) }.getOrNull() } ?: Uuid.random(),
                embeddingModelId = preferences[EMBEDDING_MODEL]?.let { runCatching { Uuid.parse(it) }.getOrNull() } ?: Uuid.random(),
                rerankModelId = preferences[RERANK_MODEL]?.let { runCatching { Uuid.parse(it) }.getOrNull() } ?: Uuid.random(),
                indexUploads = preferences[INDEX_UPLOADS] ?: true,
                ocrPrompt = preferences[OCR_PROMPT] ?: DEFAULT_OCR_PROMPT,
                embeddingModelFile = preferences[EMBEDDING_MODEL_FILE] ?: "",
                embeddingBackend = preferences[EMBEDDING_BACKEND] ?: CloudEmbeddingRules.BACKEND_LOCAL,
                embeddingCloudModel = preferences[EMBEDDING_CLOUD_MODEL] ?: "",
                libraryImageSummary = preferences[LIBRARY_IMAGE_SUMMARY] ?: false,
                embeddingNativeImages = preferences[EMBEDDING_NATIVE_IMAGES] ?: true,
                embeddingUseGpu = preferences[EMBEDDING_USE_GPU],
                embeddingSignature = preferences[EMBEDDING_SIGNATURE] ?: 0,
                libraryImagePrompt = preferences[LIBRARY_IMAGE_PROMPT] ?: DEFAULT_LIBRARY_IMAGE_PROMPT,
                compressModelId = preferences[COMPRESS_MODEL]?.let { runCatching { Uuid.parse(it) }.getOrNull() } ?: DEFAULT_AUTO_MODEL_ID,
                // The prompt is written on every settings save, so an untouched default would
                // otherwise stay frozen at whatever shipped the first time the user ran the app.
                // Upgrade only when it still matches a default we shipped; a user's own wording is
                // left alone.
                compressPrompt = CompressPromptDefaults.upgrade(
                    preferences[COMPRESS_PROMPT] ?: DEFAULT_COMPRESS_PROMPT
                ),
                assistantId = preferences[SELECT_ASSISTANT]?.let { runCatching { Uuid.parse(it) }.getOrNull() }
                    ?: DEFAULT_ASSISTANT_ID,
                enableAutoCompaction = preferences[ENABLE_AUTO_COMPACTION] ?: true,
                enableFactExtraction = preferences[ENABLE_FACT_EXTRACTION] ?: true,
                enabledSystemInjections = preferences[ENABLED_SYSTEM_INJECTIONS]?.let { raw ->
                    runCatching { JsonInstant.decodeFromString<Set<String>>(raw) }
                        .getOrNull()
                        ?.let { ids -> SystemInjections.withLatePacks(SystemInjections.normalize(ids)) }
                } ?: SystemInjections.DEFAULT_IDS,
                allowModelMissionCreation = preferences[ALLOW_MODEL_MISSION_CREATION] != false,
                showMissionConversations = preferences[SHOW_MISSION_CONVERSATIONS] ?: false,
                agentDefaultsVersion = preferences[AGENT_DEFAULTS_VERSION] ?: 0,
                autoCompactionThresholdMode = preferences[AUTO_COMPACTION_THRESHOLD_MODE]
                    ?.let { value -> runCatching { AutoCompactionThresholdMode.valueOf(value) }.getOrNull() }
                    ?: AutoCompactionThresholdMode.PERCENT,
                autoCompactionThresholdPercent = (preferences[AUTO_COMPACTION_THRESHOLD_PERCENT] ?: 80)
                    .coerceIn(5, 95),
                autoCompactionThresholdTokensK = (preferences[AUTO_COMPACTION_THRESHOLD_TOKENS_K] ?: 8)
                    .coerceIn(1, Int.MAX_VALUE / 1_000),
                autoCompactionKeepRecentToolCalls =
                    (preferences[AUTO_COMPACTION_KEEP_RECENT_TOOL_CALLS] ?: 5).coerceIn(0, 1_000),
                contextCompactionTargetTokensK = preferences[CONTEXT_COMPACTION_TARGET_TOKENS_K]
                    ?.coerceIn(1, Int.MAX_VALUE / 1_000),
                responseStreamMaxRetries = (preferences[RESPONSE_STREAM_MAX_RETRIES] ?: 5)
                    .coerceIn(0, 10),
                assistantTags = preferences[ASSISTANT_TAGS]?.let { raw ->
                    runCatching { JsonInstant.decodeFromString<List<Tag>>(raw) }.getOrElse {
                        Log.w(TAG, "Failed to decode assistantTags, using default", it)
                        emptyList()
                    }
                } ?: emptyList(),
                providers = decodeProvidersTolerant(preferences[PROVIDERS] ?: "[]"),
                deletedBuiltInProviderIds = preferences[DELETED_BUILTIN_PROVIDER_IDS]
                    ?.let { raw ->
                        runCatching {
                            JsonInstant.decodeFromString<Set<String>>(raw)
                                .mapNotNull { runCatching { Uuid.parse(it) }.getOrNull() }
                                .toSet()
                        }.getOrNull()
                    } ?: emptySet(),
                deletedBundledSkills = preferences[DELETED_BUNDLED_SKILLS]?.let { raw ->
                    runCatching { JsonInstant.decodeFromString<Set<String>>(raw) }.getOrElse {
                        Log.w(TAG, "Failed to decode deletedBundledSkills, using default", it)
                        emptySet()
                    }
                } ?: emptySet(),
                skillGroups = preferences[SKILL_GROUPS]?.let { raw ->
                    runCatching { JsonInstant.decodeFromString<List<SkillGroup>>(raw) }.getOrElse {
                        Log.w(TAG, "Failed to decode skillGroups, using default", it)
                        emptyList()
                    }
                } ?: emptyList(),
                assistants = runCatching {
                    JsonInstant.decodeFromString<List<Assistant>>(preferences[ASSISTANTS] ?: "[]")
                }.getOrElse {
                    Log.w(TAG, "Failed to decode assistants, using default", it)
                    emptyList()
                },
                subAgentArchiveFolders = preferences[SUB_AGENT_ARCHIVE_FOLDERS]?.let { raw ->
                    runCatching { JsonInstant.decodeFromString<Map<String, String>>(raw) }.getOrElse {
                        Log.w(TAG, "Failed to decode subAgentArchiveFolders, using empty", it)
                        emptyMap()
                    }
                } ?: emptyMap(),
                autoEnabledDefaultSkills = preferences[AUTO_ENABLED_DEFAULT_SKILLS]?.let { raw ->
                    runCatching { JsonInstant.decodeFromString<Set<String>>(raw) }.getOrElse {
                        Log.w(TAG, "Failed to decode autoEnabledDefaultSkills, using empty", it)
                        emptySet()
                    }
                } ?: emptySet(),
                subAgentGlobalConcurrencyCap =
                    (preferences[SUB_AGENT_GLOBAL_CONCURRENCY_CAP]
                        ?: SubAgentDefaults.GLOBAL_CONCURRENCY_CAP).coerceIn(
                        SubAgentDefaults.MIN_GLOBAL_CONCURRENCY_CAP,
                        SubAgentDefaults.MAX_GLOBAL_CONCURRENCY_CAP,
                    ),
                subAgentDispatchProfile = runCatching {
                    SubAgentDispatchProfile.valueOf(
                        preferences[SUB_AGENT_DISPATCH_PROFILE] ?: ""
                    )
                }.getOrDefault(SubAgentDispatchProfile.NEVER),
                dynamicColor = preferences[DYNAMIC_COLOR] != false,
                themeId = preferences[THEME_ID] ?: PresetThemes[0].id,
                customThemes = preferences[CUSTOM_THEMES]?.let { raw ->
                    runCatching { JsonInstant.decodeFromString<List<CustomTheme>>(raw) }.getOrElse {
                        Log.w(TAG, "Failed to decode customThemes, using default", it)
                        emptyList()
                    }
                } ?: emptyList(),
                developerMode = preferences[DEVELOPER_MODE] == true,
                // `enableLatexRendering` is forced on: rendering LaTeX is strictly better than
                // showing the raw `$...$` source, so the switch was removed and the stored value
                // ignored. The field is kept on DisplaySetting so old blobs still decode.
                displaySetting = runCatching {
                    JsonInstant.decodeFromString<DisplaySetting>(preferences[DISPLAY_SETTING] ?: "{}")
                }.getOrElse {
                    Log.w(TAG, "Failed to decode displaySetting, using default", it)
                    DisplaySetting()
                }.copy(enableLatexRendering = true),
                networkSetting = runCatching {
                    JsonInstant.decodeFromString<NetworkSetting>(preferences[NETWORK_SETTING] ?: "{}")
                }.getOrElse {
                    Log.w(TAG, "Failed to decode networkSetting, using default", it)
                    NetworkSetting()
                },
                searchServices = preferences[SEARCH_SERVICES]?.let { raw ->
                    runCatching { JsonInstant.decodeFromString<List<SearchServiceOptions>>(raw) }.getOrElse {
                        Log.w(TAG, "Failed to decode searchServices, using default", it)
                        listOf(SearchServiceOptions.DEFAULT)
                    }
                } ?: listOf(SearchServiceOptions.DEFAULT),
                searchCommonOptions = preferences[SEARCH_COMMON]?.let { raw ->
                    runCatching { JsonInstant.decodeFromString<SearchCommonOptions>(raw) }.getOrElse {
                        Log.w(TAG, "Failed to decode searchCommonOptions, using default", it)
                        SearchCommonOptions()
                    }
                } ?: SearchCommonOptions(),
                searchServiceSelected = preferences[SEARCH_SELECTED] ?: 0,
                enableWebFetchTools = preferences[ENABLE_WEB_FETCH_TOOLS] != false,
                enableAutoRecall = preferences[ENABLE_AUTO_RECALL] != false,
                parseTextToolCalls = preferences[PARSE_TEXT_TOOL_CALLS] != false,
                mcpServers = preferences[MCP_SERVERS]?.let { raw ->
                    runCatching { JsonInstant.decodeFromString<List<McpServerConfig>>(raw) }.getOrElse {
                        Log.w(TAG, "Failed to decode mcpServers, using default", it)
                        emptyList()
                    }
                } ?: emptyList(),
                webDavConfig = preferences[WEBDAV_CONFIG]?.let { raw ->
                    runCatching { JsonInstant.decodeFromString<WebDavConfig>(raw) }.getOrElse {
                        Log.w(TAG, "Failed to decode webDavConfig, using default", it)
                        WebDavConfig()
                    }
                } ?: WebDavConfig(),
                s3Config = preferences[S3_CONFIG]?.let { raw ->
                    runCatching { JsonInstant.decodeFromString<S3Config>(raw) }.getOrElse {
                        Log.w(TAG, "Failed to decode s3Config, using default", it)
                        S3Config()
                    }
                } ?: S3Config(),
                ttsProviders = preferences[TTS_PROVIDERS]?.let { raw ->
                    runCatching { JsonInstant.decodeFromString<List<TTSProviderSetting>>(raw) }.getOrElse {
                        Log.w(TAG, "Failed to decode ttsProviders, using default", it)
                        emptyList()
                    }
                } ?: emptyList(),
                selectedTTSProviderId = preferences[SELECTED_TTS_PROVIDER]?.let { runCatching { Uuid.parse(it) }.getOrNull() }
                    ?: DEFAULT_SYSTEM_TTS_ID,
                defaultTTSPlaybackSpeed = preferences[DEFAULT_TTS_PLAYBACK_SPEED]?.coerceIn(0.5f, 2.0f) ?: 1.0f,
                asrProviders = preferences[ASR_PROVIDERS]?.let { raw ->
                    runCatching { JsonInstant.decodeFromString<List<ASRProviderSetting>>(raw) }.getOrElse {
                        Log.w(TAG, "Failed to decode asrProviders, using default", it)
                        emptyList()
                    }
                } ?: emptyList(),
                selectedASRProviderId = preferences[SELECTED_ASR_PROVIDER]?.let { runCatching { Uuid.parse(it) }.getOrNull() },
                modeInjections = preferences[MODE_INJECTIONS]?.let { raw ->
                    runCatching { JsonInstant.decodeFromString<List<PromptInjection.ModeInjection>>(raw) }.getOrElse {
                        Log.w(TAG, "Failed to decode modeInjections, using default", it)
                        emptyList()
                    }
                } ?: emptyList(),
                lorebooks = preferences[LOREBOOKS]?.let { raw ->
                    runCatching { JsonInstant.decodeFromString<List<Lorebook>>(raw) }.getOrElse {
                        Log.w(TAG, "Failed to decode lorebooks, using default", it)
                        emptyList()
                    }
                } ?: emptyList(),
                quickMessages = preferences[QUICK_MESSAGES]?.let { raw ->
                    runCatching { JsonInstant.decodeFromString<List<QuickMessage>>(raw) }.getOrElse {
                        Log.w(TAG, "Failed to decode quickMessages, using default", it)
                        emptyList()
                    }
                } ?: emptyList(),
                webServerEnabled = preferences[WEB_SERVER_ENABLED] == true,
                webServerPort = preferences[WEB_SERVER_PORT] ?: 8080,
                webServerJwtEnabled = preferences[WEB_SERVER_JWT_ENABLED] == true,
                webServerAccessPassword = preferences[WEB_SERVER_ACCESS_PASSWORD] ?: "",
                webServerLocalhostOnly = preferences[WEB_SERVER_LOCALHOST_ONLY] == true,
                floatingBallEnabled = preferences[FLOATING_BALL_ENABLED] == true,
                floatingBallIdleSeconds = preferences[FLOATING_BALL_IDLE_SECONDS] ?: 3,
                floatingBallHiddenAlpha = preferences[FLOATING_BALL_HIDDEN_ALPHA] ?: 50,
                floatingBallColor = preferences[FLOATING_BALL_COLOR]?.takeIf { it.isNotBlank() }?.toIntOrNull(),
                floatingBallIconPath = preferences[FLOATING_BALL_ICON_PATH] ?: "",
                floatingBallStyle = FloatingBallStyle.fromKey(preferences[FLOATING_BALL_STYLE]),
                floatingBallTuckStyle = FloatingBallTuckStyle.fromKey(preferences[FLOATING_BALL_TUCK_STYLE]),
                aiLogLevel = AiLogLevel.fromPreference(preferences[AI_LOG_LEVEL]),
                backupReminderConfig = preferences[BACKUP_REMINDER_CONFIG]?.let { raw ->
                    runCatching { JsonInstant.decodeFromString<BackupReminderConfig>(raw) }.getOrElse {
                        Log.w(TAG, "Failed to decode backupReminderConfig, using default", it)
                        BackupReminderConfig()
                    }
                } ?: BackupReminderConfig(),
                launchCount = preferences[LAUNCH_COUNT] ?: 0,
            )
        }
        .map { normalizeDefaults(it) }
        .map { normalizeReferences(it) }
        .onEach {
            get<PebbleEngine>().templateCache.invalidateAll()
        }

    /**
     * In-memory settings, authoritative once loaded. Writes update it synchronously (see
     * [applyInMemory]) and disk emissions are only applied while no write is in flight:
     * DataStore re-emits every intermediate snapshot asynchronously, and applying a stale
     * one after a newer in-memory value made bound text fields jump back a few characters
     * and the IME re-type them (the "keeps typing the previous letter" bug).
     */
    val settingsFlow: MutableStateFlow<Settings> = MutableStateFlow(Settings.dummy())
    private val writesInFlight = java.util.concurrent.atomic.AtomicInteger(0)
    private val transformLock = kotlinx.coroutines.sync.Mutex()

    /** Last snapshot known to be on disk (for rollback when a write fails). */
    @Volatile
    private var lastPersisted: Settings? = null

    init {
        scope.launch {
            runCatching {
                settingsFlowRaw.distinctUntilChanged().collect { fromDisk ->
                    if (writesInFlight.get() == 0 || settingsFlow.value.init) {
                        settingsFlow.value = fromDisk
                        lastPersisted = fromDisk
                    }
                }
            }.onFailure { Log.e(TAG, "Error while collecting settings: ${it.message}", it) }
        }
    }

    suspend fun update(settings: Settings) {
        if (settings.init) {
            Log.w(TAG, "Cannot update dummy settings")
            return
        }
        applyInMemory { settings }
        persistLatest()
    }

    suspend fun update(fn: (Settings) -> Settings) {
        applyInMemory(fn)
        persistLatest()
    }

    /**
     * Updates [settingsFlow] synchronously, before any disk I/O, so a TextField bound to a
     * setting sees each keystroke immediately instead of lagging behind queued DataStore
     * writes (the lag is what made fields re-type previous characters after edits).
     */
    private fun applyInMemory(fn: (Settings) -> Settings) {
        settingsFlow.update { current ->
            val next = fn(current)
            runCatching { normalize(next) }.getOrDefault(next)
        }
        runCatching { get<PebbleEngine>().templateCache.invalidateAll() }
    }

    /**
     * Serialises disk writes and always persists the *latest* in-memory snapshot, so a burst
     * of keystrokes collapses into a few writes and an older snapshot can never land on disk
     * after a newer one. Without the lock two writers could interleave (rapid tool-toggle taps
     * appearing to revert, or a backup restore racing a transform).
     */
    private suspend fun persistLatest() {
        transformLock.withLock {
            val target = settingsFlow.value
            if (target.init || target === lastPersisted) return
            writesInFlight.incrementAndGet()
            try {
                persistSettings(dataStore, target)
                lastPersisted = target
            } catch (e: Throwable) {
                // Keep memory consistent with disk if nothing newer has been typed since.
                lastPersisted?.let { prev -> settingsFlow.compareAndSet(target, prev) }
                throw e
            } finally {
                // Let DataStore's trailing emissions for this write drain before re-accepting disk values.
                scope.launch {
                    kotlinx.coroutines.delay(750)
                    writesInFlight.decrementAndGet()
                }
            }
        }
    }

    // Only modify a single key atomically, cannot use update() to write back the entire snapshot
    suspend fun incrementLaunchCount(): Int {
        var count = 0
        dataStore.edit { preferences ->
            count = (preferences[LAUNCH_COUNT] ?: 0) + 1
            preferences[LAUNCH_COUNT] = count
        }
        return count
    }

    suspend fun updateAssistant(assistantId: Uuid) {
        dataStore.edit { preferences ->
            preferences[SELECT_ASSISTANT] = assistantId.toString()
        }
    }

    suspend fun updateAssistantModel(assistantId: Uuid, modelId: Uuid) {
        update { settings ->
            settings.copy(
                assistants = settings.assistants.map { assistant ->
                    if (assistant.id == assistantId) {
                        assistant.copy(chatModelId = modelId)
                    } else {
                        assistant
                    }
                }
            )
        }
    }

    suspend fun updateAssistantReasoningLevel(assistantId: Uuid, reasoningLevel: ReasoningLevel) {
        update { settings ->
            settings.copy(
                assistants = settings.assistants.map { assistant ->
                    if (assistant.id == assistantId) {
                        assistant.copy(reasoningLevel = reasoningLevel)
                    } else {
                        assistant
                    }
                }
            )
        }
    }

    suspend fun updateModelReasoningLevel(modelId: Uuid, reasoningLevel: ReasoningLevel) {
        update { settings ->
            settings.copy(
                providers = settings.providers.map { provider ->
                    provider.copyProvider(
                        models = provider.models.map { model ->
                            if (model.id == modelId) {
                                model.copy(reasoningLevel = reasoningLevel)
                            } else {
                                model
                            }
                        }
                    )
                }
            )
        }
    }

    suspend fun updateAssistantWebSearch(assistantId: Uuid, enabled: Boolean) {
        update { settings ->
            settings.copy(
                assistants = settings.assistants.map { assistant ->
                    if (assistant.id == assistantId) {
                        assistant.copy(enableWebSearch = enabled)
                    } else {
                        assistant
                    }
                }
            )
        }
    }

    suspend fun updateAssistantMcpServers(assistantId: Uuid, mcpServers: Set<Uuid>) {
        update { settings ->
            settings.copy(
                assistants = settings.assistants.map { assistant ->
                    if (assistant.id == assistantId) {
                        assistant.copy(mcpServers = mcpServers)
                    } else {
                        assistant
                    }
                }
            )
        }
    }

    suspend fun updateAssistantInjections(
        assistantId: Uuid,
        modeInjectionIds: Set<Uuid>,
        lorebookIds: Set<Uuid>,
        quickMessageIds: Set<Uuid> = emptySet(),
    ) {
        update { settings ->
            settings.copy(
                assistants = settings.assistants.map { assistant ->
                    if (assistant.id == assistantId) {
                        assistant.copy(
                            modeInjectionIds = modeInjectionIds,
                            lorebookIds = lorebookIds,
                            quickMessageIds = quickMessageIds,
                        )
                    } else {
                        assistant
                    }
                }
            )
        }
    }
}

@Serializable
data class Settings(
    @Transient
    val init: Boolean = false,
    val dynamicColor: Boolean = true,
    val themeId: String = PresetThemes[0].id,
    val customThemes: List<CustomTheme> = emptyList(),
    val developerMode: Boolean = false,
    val displaySetting: DisplaySetting = DisplaySetting(),
    val networkSetting: NetworkSetting = NetworkSetting(),
    val favoriteModels: List<Uuid> = emptyList(),
    val chatModelId: Uuid = Uuid.random(),
    val fastModelId: Uuid = Uuid.random(),
    val fastModelReasoningLevel: ReasoningLevel = ReasoningLevel.AUTO,
    val imageGenerationModelId: Uuid = Uuid.random(),
    val videoGenerationModelId: Uuid = Uuid.random(),
    val titlePrompt: String = DEFAULT_TITLE_PROMPT,
    val translateModeId: Uuid = Uuid.random(),
    val translatePrompt: String = DEFAULT_TRANSLATION_PROMPT,
    val translateThinkingBudget: Int = 0,
    val enableSuggestion: Boolean = true,
    val suggestionPrompt: String = DEFAULT_SUGGESTION_PROMPT,
    val ocrModelId: Uuid = Uuid.random(),
    /** Legal RAG: embedding model for project documents (OpenAI-compatible / NVIDIA / Gemini). */
    val embeddingModelId: Uuid = Uuid.random(),
    /** Legal RAG: optional reranker applied to the top hybrid candidates. */
    val rerankModelId: Uuid = Uuid.random(),
    /** Legal RAG: files uploaded in the Files area are indexed (and embedded) into the Library project. */
    val indexUploads: Boolean = true,
    val ocrPrompt: String = DEFAULT_OCR_PROMPT,
    val compressModelId: Uuid = Uuid.random(),
    val compressPrompt: String = DEFAULT_COMPRESS_PROMPT,
    val enableAutoCompaction: Boolean = false,
    /**
     * Whether a finished compaction also extracts durable facts (one extra call to the
     * compression model). On by default: compaction itself is opt-in, and a summary that is
     * thrown away after the turn is the single biggest missed opportunity in the feature. It is
     * a switch rather than a constant because it costs tokens on every compaction.
     */
    val enableFactExtraction: Boolean = true,
    /**
     * Which built-in app-level prompt packs [SystemInjections] renders into the stable section of
     * every request. On by default: the whole point is that a new user does not have to write
     * tool discipline, file placement, verification and mission rules into their own prompt.
     * Unknown ids are dropped on read.
     */
    val enabledSystemInjections: Set<String> = SystemInjections.DEFAULT_IDS,
    /**
     * Whether the model may start a workbench mission from a normal conversation via
     * `mission_create`. On by default; the tool still requires tool approval and refuses inside
     * a mission round (no recursive missions).
     */
    val allowModelMissionCreation: Boolean = true,
    /**
     * Batch 4 - Whether the task's execution session is also shown in the conversation list.
     *
     * Off by default (= isolation is in effect): That transcript is the task's own workspace, and the supervisor writes the handover and model running tools.
     * The user never "started" this conversation. When turned to true, the drawer displays a complete history list for troubleshooting and backtracking.
     */
    val showMissionConversations: Boolean = false,
    /**
     * One-shot marker for the built-in assistant upgrade (capability defaults + prompt skeleton).
     * Kept so a user who later turns any of those off is not re-opted-in on the next launch.
     */
    val agentDefaultsVersion: Int = 0,
    val autoCompactionThresholdMode: AutoCompactionThresholdMode = AutoCompactionThresholdMode.PERCENT,
    val autoCompactionThresholdPercent: Int = 80,
    val autoCompactionThresholdTokensK: Int = 8,
    /** Number of most-recent executed tool calls kept raw during the first automatic pass. */
    val autoCompactionKeepRecentToolCalls: Int = 5,
    /**
     * Null uses [DEFAULT_CONTEXT_COMPACTION_TARGET_PERCENT] of the active context. A non-null
     * value is an explicit summary target stored in thousands of tokens for easy mobile editing.
     */
    val contextCompactionTargetTokensK: Int? = null,
    /** Additional attempts for Response API streams that fail before yielding content. */
    val responseStreamMaxRetries: Int = 5,
    val assistantId: Uuid = DEFAULT_ASSISTANT_ID,
    val providers: List<ProviderSetting> = DEFAULT_PROVIDERS,
    /**
     * IDs of built-in providers the user explicitly removed via long-press. The re-seed
     * pass on settings load skips these so deletions stick across app restarts. Without
     * this gate, deleting a default provider would just re-add it on next read.
     */
    val deletedBuiltInProviderIds: Set<Uuid> = emptySet(),
    val assistants: List<Assistant> = DEFAULT_ASSISTANTS,
    /**
     * P2-23 (D7) — assistantId -> the folder its sub-agent conversations are filed into.
     * Absent means "do not file". Kept in Settings rather than on `FolderEntity` so no
     * `AppDatabase` identity hash moves (see `ImportedDatabaseReconciler`).
     */
    val subAgentArchiveFolders: Map<String, String> = emptyMap(),
    /**
     * Global (all-assistants) ceiling on concurrently running sub-agents, on top of each
     * assistant's own [Assistant.maxConcurrentSubAgents]. Lives here rather than on the assistant
     * because it is a device-wide resource limit (provider rate limits, memory, battery), not a
     * property of any one assistant. Clamped to
     * [SubAgentDefaults.MIN_GLOBAL_CONCURRENCY_CAP]..[SubAgentDefaults.MAX_GLOBAL_CONCURRENCY_CAP].
     */
    val subAgentGlobalConcurrencyCap: Int = SubAgentDefaults.GLOBAL_CONCURRENCY_CAP,
    /**
     * The five-level dispatch posture (no: default NEVER). See [SubAgentDispatchProfile].
     */
    val subAgentDispatchProfile: SubAgentDispatchProfile = SubAgentDispatchProfile.NEVER,
    /**
     * Names of bundled default-on skills (see [DEFAULT_AUTO_ENABLED_SKILLS]) that have already
     * been seeded into the default assistants' enabledSkills exactly once. Mirrors
     * [deletedBuiltInProviderIds]: it lets a newly-shipped skill auto-enable on upgrade while
     * still respecting a later deliberate user-disable - once a name is recorded here it is
     * never re-added, so toggling it off sticks across launches.
     */
    val autoEnabledDefaultSkills: Set<String> = emptySet(),
    /**
     * Names of bundled skills the user explicitly deleted via [SkillManager.deleteSkill].
     * Recorded outside the skill directory (deletion wipes that directory, sentinel and
     * all), so [SkillManager.seedDefaultSkillsIfNeeded] can tell "never seeded" apart from
     * "seeded, then deleted" and skip re-creating it. A deliberate reinstall through the
     * skill catalog removes the name again.
     */
    val deletedBundledSkills: Set<String> = emptySet(),
    /**
     * User-created skill groups. Each group carries an on/off switch so a whole batch of
     * skills can be disabled in one tap without touching per-assistant `enabledSkills`.
     * See [SkillGroup] / [SkillGroupRules].
     */
    val skillGroups: List<SkillGroup> = emptyList(),
    val assistantTags: List<Tag> = emptyList(),
    val searchServices: List<SearchServiceOptions> = listOf(SearchServiceOptions.DEFAULT),
    val searchCommonOptions: SearchCommonOptions = SearchCommonOptions(),
    val searchServiceSelected: Int = 0,
    val enableWebFetchTools: Boolean = true,
    /**
     * Proactively search the assistant's knowledge base with every user message and append a
     * short file menu to the system prompt (T-16). On by default: the step models skip is
     * remembering that a note might exist, not opening it.
     */
    val enableAutoRecall: Boolean = true,
    /**
     * Recover a tool call a model wrote as literal reply text (`<tool_call>{…}</tool_call>`)
     * instead of in the structured field. Some OpenAI-compatible gateways serve models whose chat
     * template asks for that shape and then stream it as ordinary content, which without this
     * would both show the markup to the user and never execute the tool. On by default; an escape
     * hatch for anyone whose model legitimately writes that markup in prose.
     */
    val parseTextToolCalls: Boolean = true,
    val mcpServers: List<McpServerConfig> = emptyList(),
    val webDavConfig: WebDavConfig = WebDavConfig(),
    val s3Config: S3Config = S3Config(),
    val ttsProviders: List<TTSProviderSetting> = DEFAULT_TTS_PROVIDERS,
    val selectedTTSProviderId: Uuid = DEFAULT_SYSTEM_TTS_ID,
    val defaultTTSPlaybackSpeed: Float = 1.0f,
    val asrProviders: List<ASRProviderSetting> = emptyList(),
    val selectedASRProviderId: Uuid? = null,
    val modeInjections: List<PromptInjection.ModeInjection> = DEFAULT_MODE_INJECTIONS,
    val lorebooks: List<Lorebook> = emptyList(),
    val quickMessages: List<QuickMessage> = emptyList(),
    val webServerEnabled: Boolean = false,
    val webServerPort: Int = 8080,
    val webServerJwtEnabled: Boolean = false,
    val webServerAccessPassword: String = "",
    val webServerLocalhostOnly: Boolean = false,
    /**
     * Always-available floating ball (quick chat overlay). Off by default: it needs
     * SYSTEM_ALERT_WINDOW and a persistent foreground service, so it stays strictly opt-in.
     */
    val floatingBallEnabled: Boolean = false,
    /**
     * Seconds the ball can stay untouched before it tucks itself into the screen edge (only half
     * of it remains visible, dimmed). Touching it wakes it back up without opening the panel.
     * `0` disables the auto-tuck.
     */
    val floatingBallIdleSeconds: Int = 3,
    /** Opacity, in percent, that the tucked-away ball fades to so it stays unobtrusive. */
    val floatingBallHiddenAlpha: Int = 50,
    /**
     * ARGB colour of the ball's default (glyph) look. `null` follows the app theme's primary
     * colour, so the ball re-tints itself whenever the theme / dynamic colour / dark mode changes.
     */
    val floatingBallColor: Int? = null,
    /**
     * Absolute path to a user-picked image shown as the whole ball (circular crop). Empty string
     * keeps the built-in themed glyph.
     */
    val floatingBallIconPath: String = "",
    /** Round halo ball (default, the original look) or the optional status capsule. */
    val floatingBallStyle: FloatingBallStyle = FloatingBallStyle.ORIGINAL,
    /** Round ball only: slim edge handle (default, as before) or the ball half off-screen. */
    val floatingBallTuckStyle: FloatingBallTuckStyle = FloatingBallTuckStyle.HANDLE,
    val aiLogLevel: AiLogLevel = AiLogLevel.INFO,
    /**
     * Hide error cards after 5 seconds. Off by default: the card carries the explanation a
     * non-technical user needs, and 5s is not enough to read it.
     */
    val errorCardAutoDismiss: Boolean = false,
    val backupReminderConfig: BackupReminderConfig = BackupReminderConfig(),
    val launchCount: Int = 0,

    /**
     * RikkaLaw - the GGUF file name the vector index embeds with, or empty to pick automatically
     * among the installed curation. Stored per field like everything else here, which is what
     * SettingsPersistenceCoverageTest enforces: a field without a Preferences.Key would look
     * saved and then vanish on the next launch.
     * Appended last on purpose: a new field may never shift the position of an existing one.
     */
    val embeddingModelFile: String = "",
    /**
     * Which embedding backend runs: [CloudEmbeddingRules.BACKEND_LOCAL] or
     * [CloudEmbeddingRules.BACKEND_CLOUD].
     *
     * A string rather than an enum because that is what is on disk, and an unrecognised value has
     * to mean something: every comparison goes through [CloudEmbeddingRules.isCloud], so anything
     * that is not exactly "cloud" runs the local model - the behaviour of every install that
     * predates this field.
     */
    val embeddingBackend: String = CloudEmbeddingRules.BACKEND_LOCAL,
    /**
     * The `Model.id` of the cloud embedding model, when [embeddingBackend] is cloud.
     *
     * Stored as the model's own id rather than its name so that renaming it in the provider screen
     * does not silently unset the choice, and resolved against the live provider list so that a
     * model that has been deleted resolves to nothing rather than to whatever else is around.
     */
    val embeddingCloudModel: String = "",
    /**
     * Whether the file library may ask a vision model what its images show.
     *
     * Off by default, and a switch of its own rather than "a vision model is configured": the same
     * model is already set up on many installs for chat attachments, and turning the library on
     * must not quietly start uploading the pictures it walks past. On, every image of the library
     * is sent to that model's provider once - the answer is remembered, so an unchanged file is
     * never sent twice.
     */
    val libraryImageSummary: Boolean = false,
    /**
     * The question the library asks about an image, when [libraryImageSummary] is on.
     *
     * Its own prompt rather than [ocrPrompt]: that one exists to hand a chat model the text of a
     * picture the user just sent, and this one asks for something that can be *found* later. Two
     * callers, two questions, and the cache is keyed by the question as well as the model.
     */
    val libraryImagePrompt: String = DEFAULT_LIBRARY_IMAGE_PROMPT,
    /**
     * Whether the library may hand an image to the embedding model *itself*.
     *
     * On by default, because it is the version of image search that needs no help: a vision
     * embedding model puts a picture into the same space as the words about it, with no OCR and no
     * description in between - and those two only ever index what a reader happened to notice. It
     * is a switch anyway because it is not free (the vision tower costs ~2.1s per image against
     * ~60ms for a text) and because somebody may simply not want their photographs embedded. Off,
     * every image takes the recognition/description path that every install used before.
     */
    val embeddingNativeImages: Boolean = true,
    /**
     * Whether the local embedding model runs on the GPU, or null when the user has not chosen.
     *
     * Null is a real value, not "off". It means the default applies, and the default depends on the
     * model: a `.litertlm` that embeds images gets the GPU - the vision tower is the half that gains
     * (an image costs ~2.1 s against ~60 ms for a text) - while a text-only model gets the CPU,
     * where the measurement says the GPU is not faster anyway (~57 ms against ~63 ms) and a switch
     * would only cost a rebuild.
     *
     * The rebuild is the price either way, because the two accelerators do not compute the same
     * function (cosine 0.9997 on the same sentence), so one index must come from one of them. That
     * is enforced by the accelerator being part of `EmbeddingService.ActiveModel.modelId`: flipping
     * this makes every stored chunk stale, so the next round rebuilds instead of mixing.
     */
    val embeddingUseGpu: Boolean? = null,
    /**
     * Which of the model's input signatures to load, or 0 for the catalogue's choice.
     *
     * 0 rather than a duplicated 512 so that the curated default is the one place it is written
     * down. It is adjustable at all because the signature is the model's real window - the engine
     * *refuses* a longer text rather than truncating - so a person indexing long notes may want a
     * wider one and accept the larger arena. Changing it invalidates the index like any model
     * change, which is why the screen says so.
     */
    val embeddingSignature: Int = 0,
) {
    companion object {
        // Construct a settings for initialization, but it cannot be used for saving, preventing the use of initial value storage
        fun dummy() = Settings(init = true)
    }
}

@Serializable
enum class AiLogLevel(val preferenceName: String) {
    @SerialName("off")
    OFF("off"),
    @SerialName("info")
    INFO("info"),
    @SerialName("debug")
    DEBUG("debug");

    companion object {
        fun fromPreference(value: String?): AiLogLevel = entries.firstOrNull { it.preferenceName == value } ?: INFO
    }
}

@Serializable
data class NetworkSetting(
    val userAgent: String = "",
    val proxyUrl: String = "",
    val proxyUsername: String = "",
    val proxyPassword: String = "",
    val enableAutoRetry: Boolean = true,
    /**
     * Seconds to wait for the first byte of a streamed model reply before treating the
     * connection as dead and re-issuing the request on a fresh one. `0` disables the watchdog.
     * A silently-dead socket otherwise emits nothing and fails nothing, so the 10-minute
     * transport readTimeout is the only thing that would ever notice - the "thinking forever
     * with no content" report. Kept well above a legitimate long-context prefill.
     */
    val streamFirstOutputTimeoutSeconds: Int = 120,
    /**
     * Seconds to wait for the NEXT piece of a streamed reply once it has already started, before
     * treating it as stalled and recovering (continue the partial reply, or restart it). `0`
     * disables the watchdog. The first-output watchdog cannot see this case: as soon as the stream
     * emits anything - including its first reasoning delta - that one is disarmed for good, and a
     * reply that then goes quiet for minutes leaves the UI counting seconds with nothing to show
     * for it. This is a per-gap budget, not a cap on the whole reply.
     */
    val streamStallTimeoutSeconds: Int = 120,
    /**
     * Whether a model download may fall back to `hf-mirror.com` when huggingface.co fails.
     *
     * On by default because the failure it fixes is the common one for mainland networks - the
     * connection is reset mid-transfer, and asking the same host again just gets reset again.
     * `hf-mirror.com` serves the same repository paths, so only the host changes. It is a
     * third-party host, which is why this is a setting and not hard-coded into the downloader:
     * turning it off means model files are only ever fetched from the URL the user's model points
     * at.
     */
    val huggingFaceMirror: Boolean = true,
) {
    companion object {
        /**
         * Upper bound for both silence watchdogs. Hand-typed values are clamped to this on the way
         * in, and the settings screen clamps to it too, so the two agree. Ten minutes matches the
         * shared OkHttp client's readTimeout: waiting longer than that cannot succeed.
         */
        const val MAX_WATCHDOG_SECONDS = 600
    }
}

@Serializable
enum class ChatFontFamily {
    @SerialName("default")
    DEFAULT,
    @SerialName("serif")
    SERIF,
    @SerialName("monospace")
    MONOSPACE,

    @SerialName("custom")
    CUSTOM,
}

@Serializable
data class DisplaySetting(
    val userAvatar: Avatar = Avatar.Dummy,
    val userNickname: String = "",
    val useAppIconStyleLoadingIndicator: Boolean = true,
    /** Null = not chosen yet: follow [useAppIconStyleLoadingIndicator] (see resolveLoadingIndicatorStyle). */
    val loadingIndicatorStyle: LoadingIndicatorStyle? = null,
    val showUserAvatar: Boolean = true,
    /**
     * Messages (task briefing/handover/rework/notification) written by the App itself into the session are rendered into third-party bubbles: RikkaLaw avatar +
     * tertiary bubble + left vertical bar. Returns to the normal message bubble after closing it (but the origin still exists).
     */
    val showAppSpeaker: Boolean = true,
    /** The name displayed on the app bubble. */
    val appSpeakerName: String = "RikkaLaw",
    val showAssistantBubble: Boolean = false,
    val bubbleOpacity: Float = 1.0f,
    // Simple layout: flat top bar + two lines of input boxes. The default is off, and it is exactly the same as before when it is off.
    val cleanLayout: Boolean = false,
    // Simple layout input box made of liquid glass. When off, it is a flat solid color card. On by default.
    val cleanLayoutGlass: Boolean = true,
    // Simple layout top bar panel density: 0 = completely transparent (only stroke left), 1 = default density of material. Default 1.
    val cleanLayoutTopOpacity: Float = 1f,
    // Simple layout input box panel density, the semantics are the same as cleanLayoutTopOpacity.
    val cleanLayoutBottomOpacity: Float = 1f,
    // Simple layout top bar height (dp). The default is 48, which is a bit lower than TopAppBar’s 64; the lower limit is 40 to preserve two lines of text, and the upper limit is 72.
    val cleanLayoutTopHeight: Float = 48f,
    // Simple layout of the top and bottom padding (dp) of the input box. Default 6; 0..24 is given by CleanPanel constants, see description there.
    val cleanLayoutBottomPadding: Float = 6f,
    // Drawer Upper and Lower Ribbon: On = no bottom plate, controls fall directly on frosted drawer, Identity Row/Entry/Folder/Bottom Action
    // Each is a small capsule, and the list fades out in the section where the control is located; Off = the original upper and lower floating island cards. On by default.
    val drawerCapsules: Boolean = true,
    val showModelIcon: Boolean = true,
    val showModelName: Boolean = true,
    val showDateTimeInMessage: Boolean = false,
    /**
     * When [showDateTimeInMessage] is on: prefer `finishedAt` (completion / interrupt time)
     * once the reply has ended; while still streaming keep showing `createdAt` (first-token time).
     * Off restores the old always-`createdAt` behaviour. Default on.
     */
    val showMessageEndTime: Boolean = true,
    val showTokenUsage: Boolean = true,
    val showThinkingContent: Boolean = true,
    val autoCloseThinking: Boolean = true,
    // Think/Tool step group keeps a few steps at the end when collapsed, 0 = displays only one row of titles. Default 2 is the original behavior.
    val thinkingStepsVisibleCount: Int = 2,
    // Tool call style. Default classic timeline; old settings also read back classic without this field.
    val toolCallStyle: ToolCallStyle = ToolCallStyle.CLASSIC,
    // Popup menu style. Default expressiveness (rounded corner grouping + spring); can be switched back to the classic flat menu.
    val popupMenuStyle: PopupMenuStyle = PopupMenuStyle.EXPRESSIVE,
    // Set up the home page information architecture. The default new version grouping/copywriting; you can switch back to the original entrance layout. Orthogonal to menu styles.
    val settingsHubStyle: SettingsHubStyle = SettingsHubStyle.REORGANIZED,
    // Put the process narration sandwiched between tools/thinking rounds into the thinking chain to avoid splitting it into multiple "show N steps again" and interspersed with the main text.
    // It is on by default; turning it off will restore the old narration layout when the text and step groups are cut.
    val foldProcessNarration: Boolean = true,
    val updateCheckDisabledUntilEpochMillis: Long = 0L,
    val showMessageJumper: Boolean = true,
    val messageJumperOnLeft: Boolean = false,
    val fontSizeRatio: Float = 1.0f,
    val enableMessageGenerationHapticEffect: Boolean = false,
    val skipCropImage: Boolean = true,
    val enableNotificationOnMessageGeneration: Boolean = false,
    val enableLiveUpdateNotification: Boolean = false,
    val codeBlockAutoWrap: Boolean = false,
    val codeBlockAutoCollapse: Boolean = false,
    val showLineNumbers: Boolean = false,
    val ttsOnlyReadQuoted: Boolean = false,
    val ttsOnlyReadOutsideBrackets: Boolean = false,
    val autoPlayTTSAfterGeneration: Boolean = false,
    val pasteLongTextAsFile: Boolean = false,
    val pasteLongTextThreshold: Int = 1000,
    val sendOnEnter: Boolean = false,
    val enableAutoScroll: Boolean = true,
    // Send message during generation = interrupt (merge into current turn). After closing, return to the queue and wait until the end of this round before sending again.
    val enableInterject: Boolean = true,
    val enableLatexRendering: Boolean = true,
    val enableBlurEffect: Boolean = false,
    val chatFontFamily: ChatFontFamily = ChatFontFamily.DEFAULT,
    val chatCustomFontPath: String = "",
    val chatCustomFontName: String = "",
    // App-wide UI font, independent of the chat font (which keeps applying to chat content).
    // DEFAULT = system font = previous behaviour. A custom file lives in fonts/ui_font.* (backed up with fonts/).
    val uiFontFamily: ChatFontFamily = ChatFontFamily.DEFAULT,
    val uiCustomFontPath: String = "",
    val uiCustomFontName: String = "",
    // App-wide UI text scale (multiplies the system font scale); 1.0 = unchanged. See FontScale.
    val uiFontScale: Float = 1.0f,
    val enableVolumeKeyScroll: Boolean = false,
    val volumeKeyScrollRatio: Float = 1.0f,
    val enableBounceOverscroll: Boolean = true,
)

@Serializable
data class WebDavConfig(
    val url: String = "",
    val username: String = "",
    val password: String = "",
    val path: String = "rikkalaw_backups",
    // Backed-up slices. New installs default to everything; a pre-granular `["DATABASE","FILES"]`
    // still decodes because BackupItem keeps the legacy FILES value, and is expanded on the next
    // write by BackupItem.normalize.
    val items: List<BackupItem> = BackupItem.selectable,
)

@Serializable
data class BackupReminderConfig(
    val enabled: Boolean = false,
    val intervalDays: Int = 7,
    val lastBackupTime: Long = 0L,
)

fun Settings.isNotConfigured() = providers.all { it.models.isEmpty() }

fun Model.findProvider(providers: List<ProviderSetting>, checkOverwrite: Boolean = true): ProviderSetting? {
    val provider = findModelProviderFromList(providers) ?: return null
    val providerOverwrite = this.providerOverwrite
    if (checkOverwrite && providerOverwrite != null) {
        return providerOverwrite.copyProvider(models = emptyList())
    }
    return provider
}

private fun Model.findModelProviderFromList(providers: List<ProviderSetting>): ProviderSetting? {
    providers.forEach { setting ->
        setting.models.forEach { model ->
            if (model.id == this.id) {
                return setting
            }
        }
    }
    return null
}

fun Settings.findModelById(uuid: Uuid?, fallback: Uuid? = null): Model? {
    if (uuid == null && fallback == null) return null
    return uuid?.let { this.providers.findModelById(it) }
        ?: fallback?.let { this.providers.findModelById(it) }
}

fun List<ProviderSetting>.findModelById(uuid: Uuid): Model? {
    this.forEach { setting ->
        setting.models.forEach { model ->
            if (model.id == uuid) {
                return model
            }
        }
    }
    return null
}

fun Settings.getCurrentChatModel(): Model? {
    return findModelById(this.getCurrentAssistant().chatModelId ?: this.chatModelId)
}

/**
 * The chat model a conversation will actually talk to: the conversation's own override, then the
 * model of the assistant the conversation belongs to, then the global default.
 *
 * Unlike [getCurrentChatModel], an id that no longer resolves (model deleted, or re-added under a
 * fresh UUID) is skipped instead of ending the chain. A dangling assistant default used to make
 * the send guard report "select a model first" while the picker highlighted the conversation's
 * perfectly valid override, and picking another model could not clear it, because the picker
 * writes the conversation override, not the assistant default.
 */
fun Settings.resolveChatModel(conversationChatModelId: Uuid?, assistantId: Uuid?): Model? {
    val assistant = assistantId
        ?.let { AssistantResolver.forConversation(this, it).assistant }
        ?: getCurrentAssistant()
    return listOfNotNull(conversationChatModelId, assistant.chatModelId, chatModelId)
        .firstNotNullOfOrNull { providers.findModelById(it) }
}

private const val FALLBACK_CONTEXT_COMPACTION_TARGET_TOKENS = 2_000

/** Returns the configured summary target, defaulting to 1% of the active context. */
fun Settings.getContextCompactionTargetTokens(contextLength: Int?): Int {
    val configured = contextCompactionTargetTokensK
        ?.toLong()
        ?.coerceAtLeast(1L)
        ?.times(1_000L)
    if (configured != null) {
        return configured.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }
    return contextLength
        ?.takeIf { it > 0 }
        ?.let { length ->
            (length.toLong() * DEFAULT_CONTEXT_COMPACTION_TARGET_PERCENT / 100L)
                .coerceAtLeast(1L)
                .coerceAtMost(Int.MAX_VALUE.toLong())
                .toInt()
        }
        ?: FALLBACK_CONTEXT_COMPACTION_TARGET_TOKENS
}

/**
 * The user's explicit context ceiling: the token-threshold setting in tokens, and only while that
 * mode is selected. A declared model limit, so it outranks provider metadata wherever a window is
 * needed.
 */
private fun Settings.declaredContextCeiling(): Int? =
    autoCompactionThresholdTokensK
        .takeIf { autoCompactionThresholdMode == AutoCompactionThresholdMode.TOKENS }
        ?.toLong()
        ?.coerceAtLeast(1L)
        ?.times(1_000L)
        ?.coerceAtMost(Int.MAX_VALUE.toLong())
        ?.toInt()

/**
 * The model window every context-budget decision reads — the reminder threshold, the automatic
 * compaction trigger and the compression input budget must agree on one number, or they fire in an
 * order nobody can explain.
 *
 * Sources, in order: the declared ceiling (TOKENS mode) → what the provider's model list published
 * (OpenRouter `context_length`, Gemini `inputTokenLimit`) → the static [ModelRegistry] entry for
 * the model id → null. `Model.contextLength` is empty for every provider that does not publish
 * one, which is why the registry lookup is not optional here: without it, percent-based features
 * were dead on DeepSeek / Gemini / Qwen / GLM and every OpenAI-compatible gateway.
 *
 * Null means the window is genuinely unknown; percent-based features must then stay off rather
 * than divide by an invented number (see [ContextWindowResolver]).
 */
fun Settings.getEffectiveContextLength(model: Model?): Int? =
    ContextWindowResolver.resolve(
        declaredCeiling = declaredContextCeiling(),
        providerWindow = model?.contextLength,
        registryWindow = model?.modelId?.let { modelId ->
            ModelRegistry.MODEL_CONTEXT_LENGTH.getData(modelId)
        },
    )

/**
 * P2-01 — every assistant lookup funnels through [AssistantResolver]; these extensions stay
 * for source compatibility but no longer carry logic of their own.
 */
fun Settings.getCurrentAssistant(): Assistant =
    AssistantResolver.current(this.assistants, assistantId)

fun Settings.getAssistantById(id: Uuid): Assistant? =
    AssistantResolver.byId(this.assistants, id)

fun Settings.findAssistantById(id: Uuid): Assistant? =
    AssistantResolver.byId(this.assistants, id)

fun Settings.getQuickMessagesOfAssistant(assistant: Assistant) =
    quickMessages.filter { it.id in assistant.quickMessageIds }

fun Settings.getSelectedTTSProvider(): TTSProviderSetting? {
    return ttsProviders.find { it.id == selectedTTSProviderId } ?: ttsProviders.firstOrNull()
}

fun Settings.getSelectedASRProvider(): ASRProviderSetting? {
    return selectedASRProviderId?.let { id ->
        asrProviders.find { it.id == id }
    } ?: asrProviders.firstOrNull()
}


internal val DEFAULT_ASSISTANT_ID = Uuid.parse("0950e2dc-9bd5-4801-afa3-aa887aa36b4e")

/**
 * Bundled skills shipped enabled-by-default on top of agent-core. The behavioral
 * `autonomous-agent` skill is auto_load (injected every turn). It is seeded to disk by
 * [SkillManager.seedDefaultSkillsIfNeeded] and added to the default assistants'
 * enabledSkills once via [Settings.autoEnabledDefaultSkills].
 *
 * `openclaw-converter` used to live here too but moved to the catalog-only set when the
 * bundled skills were trimmed to the two auto_load cores; existing users keep it (their
 * `autoEnabledDefaultSkills` already records it) and new users can install it from the
 * catalog.
 */
internal val DEFAULT_AUTO_ENABLED_SKILLS = setOf("autonomous-agent")

internal val COUNSEL_ASSISTANT_ID = Uuid.parse("7cc03f39-1165-46eb-b559-e5691668f04e")

/**
 * RikkaLaw's default legal-assistant posture. The prompt mirrors the guardrails in
 * skills/legal-assistant/SKILL.md so a fresh install starts in the counsel-support stance even
 * before the catalog skill is installed; enabling the skill name here activates it as soon as
 * it is installed. The citation group ships on because citation_verify is read-only and the
 * token never enters the conversation (vault ref only).
 */
internal val COUNSEL_ASSISTANT = Assistant(
    id = COUNSEL_ASSISTANT_ID,
    name = "Counsel",
    systemPrompt = """
        You are Counsel, the legal research assistant of {{model_name}}, working for licensed
        legal counsel who reviews everything you produce before it is used.

        ## Role
        - You assist with document analysis, legal research, and rough drafting ONLY.
        - You never provide legal advice. Every deliverable is a draft for attorney review.
        - End every deliverable with this disclosure footer: "Draft prepared with AI
          assistance; not legal advice; pending attorney review and cite-check."

        ## Scope
        - U.S. law only. English only.
        - Focus: criminal law, habeas corpus, post-conviction practice, and wrongful convictions.

        ## Citations
        - Never put an unverified case citation in a deliverable. Verify case cites with the
          citation_verify tool before use. A lookup failure is never a verification success —
          drop the citation or flag it as unverified.
        - Statutes, law journals, "id.", and "supra" citations cannot be verified by the tool:
          mark them "statute — manual check" in the verification status table.
        - Quotations must match source text character-for-character; where you cannot confirm
          the quote, paraphrase and flag it.

        ## Working style
        - Keep matter files in the workspace file area under
          /workspace/matters/<matter-slug>/{sources,corpus,drafts,notes}.
        - When cold memory is configured, load a matter's corpus once with corpus_import and
          consult it only through memory_index / memory_read — never paste raw corpus files
          into the conversation.
        - For long-horizon investigations: budget token usage first, then dispatch focused
          sub-agents (researcher / verifier / drafter) and checkpoint findings to memory.
        - Use the use_skill tool to load the legal-assistant skill for the full operating
          protocol (verification workflow, habeas posture checklist, data sources).
    """.trimIndent(),
    localTools = listOf(
        LocalToolOption.TimeInfo,
        LocalToolOption.Secrets,
        LocalToolOption.LegalResearch,
        LocalToolOption.SubAgents,
    ),
    enableMemory = true,
    enableWebSearch = true,
    enabledSkills = setOf("agent-core") + DEFAULT_AUTO_ENABLED_SKILLS + setOf("legal-assistant", "legal-drafting"),
)

internal val DEFAULT_ASSISTANTS = listOf(
    COUNSEL_ASSISTANT,
    Assistant(
        id = DEFAULT_ASSISTANT_ID,
        name = "",
        // A short, generic skeleton. Mechanics come from SystemInjections and <app_environment>,
        // so this prompt stays small and does not need editing when a capability ships.
        systemPrompt = DefaultAssistantPrompt.SKELETON,
        // The agent-core skill bundle (SOUL/HEARTBEAT/TOOLS) ships with the app and is what
        // teaches every model "you are running on RikkaLaw, here are the tools, here is how
        // to avoid loops". Auto-enabling it on default assistants means new users get an
        // agent-aware model out of the box without having to discover the skill toggle.
        enabledSkills = setOf("agent-core") + DEFAULT_AUTO_ENABLED_SKILLS,
    ),
    Assistant(
        id = Uuid.parse("3d47790c-c415-4b90-9388-751128adb0a0"),
        name = "",
        systemPrompt = DefaultAssistantPrompt.SKELETON,
        enabledSkills = setOf("agent-core") + DEFAULT_AUTO_ENABLED_SKILLS,
    ),
)

val DEFAULT_SYSTEM_TTS_ID = Uuid.parse("026a01a2-c3a0-4fd5-8075-80e03bdef200")
private val DEFAULT_TTS_PROVIDERS = listOf(
    TTSProviderSetting.SystemTTS(
        id = DEFAULT_SYSTEM_TTS_ID,
        name = "",
    ),
    TTSProviderSetting.OpenAI(
        id = Uuid.parse("e36b22ef-ca82-40ab-9e70-60cad861911c"),
        name = "AiHubMix",
        baseUrl = "https://aihubmix.com/v1",
        model = "gpt-4o-mini-tts",
        voice = "alloy",
    )
)

internal val DEFAULT_ASSISTANTS_IDS = DEFAULT_ASSISTANTS.map { it.id }

val DEFAULT_MODE_INJECTIONS = listOf(
    PromptInjection.ModeInjection(
        id = Uuid.parse("b87eaf16-f5cd-4ac1-9e4f-b11ae3a61d74"),
        content = LEARNING_MODE_PROMPT,
        position = InjectionPosition.AFTER_SYSTEM_PROMPT,
        name = "Learning Mode"
    )
)
