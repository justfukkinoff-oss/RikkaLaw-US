package me.rerere.rikkalaw.di

import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json
import me.rerere.rikkalaw.AppScope
import me.rerere.rikkalaw.BuildConfig
import me.rerere.rikkalaw.data.ai.AILoggingManager
import me.rerere.rikkalaw.data.ai.tools.ChatToolFactory
import me.rerere.rikkalaw.data.ai.tools.LocalTools
import me.rerere.rikkalaw.data.ai.tools.local.BiometricResultBuffer
import me.rerere.rikkalaw.data.ai.tools.local.CameraResultBuffer
import me.rerere.rikkalaw.data.event.AppEventBus
import me.rerere.rikkalaw.data.ai.tools.local.InteractiveToolStreamer
import me.rerere.rikkalaw.data.datastore.getCurrentAssistant
import me.rerere.rikkalaw.data.repository.ScheduledJobRepository
import me.rerere.rikkalaw.data.repository.SshHostRepository
import me.rerere.rikkalaw.data.repository.TelegramChatRepository
import me.rerere.rikkalaw.data.notifications.NotificationListenerPreferences
import me.rerere.rikkalaw.data.telegram.TelegramBotClient
import me.rerere.rikkalaw.data.telegram.TelegramBotPreferences
import me.rerere.rikkalaw.service.ChatService
import me.rerere.rikkalaw.service.CronJobScheduler
import me.rerere.rikkalaw.ui.pages.extensions.workspace.WorkspaceTerminalSessionManager
import me.rerere.rikkalaw.utils.EmojiData
import me.rerere.rikkalaw.utils.EmojiUtils
import me.rerere.rikkalaw.runtime.util.JsonInstant
import me.rerere.rikkalaw.utils.SoundEffectPlayer
import me.rerere.rikkalaw.web.WebServerManager
import me.rerere.tts.provider.TTSManager
import org.koin.dsl.module

val appModule = module {
    single<Json> { JsonInstant }
    // RikkaLaw legal RAG: on-device index, model clients, ingestion and hybrid retrieval.
    single { me.rerere.rikkalaw.legal.rag.LegalIndex(get()) }
    single { me.rerere.rikkalaw.legal.rag.EmbeddingClient(get<okhttp3.OkHttpClient>()) }
    single { me.rerere.rikkalaw.legal.rag.RerankClient(get<okhttp3.OkHttpClient>()) }
    single { me.rerere.rikkalaw.legal.rag.LegalIngestor(get(), get(), get(), get()) }
    single { me.rerere.rikkalaw.legal.rag.LegalRetriever(get(), get(), get(), get()) }
    single { me.rerere.rikkalaw.legal.rag.LegalOcr(get(), get(), get(), get(), get()) }

    single {
        AppEventBus()
    }

    single { CameraResultBuffer() }
    single { BiometricResultBuffer() }
    // Phase 25 — NFC reader-mode + SAF directory-picker Activity bridges, and the SAF
    // tree-grant store backing the ExternalStorage tools.
    single { me.rerere.rikkalaw.data.ai.tools.local.NfcResultBuffer() }
    single { me.rerere.rikkalaw.data.ai.tools.local.SafPickerResultBuffer() }
    single { me.rerere.rikkalaw.data.storage.StorageVolumeGrantStore(get()) }

    single { ScheduledJobRepository(get<me.rerere.rikkalaw.data.db.AppDatabase>().scheduledJobDao()) }
    single { me.rerere.rikkalaw.data.repository.ScheduledJobRunRepository(get<me.rerere.rikkalaw.data.db.AppDatabase>().scheduledJobRunDao()) }
    single { me.rerere.rikkalaw.service.DirectModeActionRunner(get()) }
    single { CronJobScheduler(get(), get()) }
    single { SshHostRepository(get<me.rerere.rikkalaw.data.db.AppDatabase>().sshHostDao()) }
    single { TelegramChatRepository(get<me.rerere.rikkalaw.data.db.AppDatabase>().telegramChatDao()) }
    single { TelegramBotPreferences(get()) }
    single { me.rerere.rikkalaw.browser.BrowserPreferences(get()) }
    single { me.rerere.rikkalaw.data.preferences.TermuxPreferences(get()) }
    // Pass 3: Telegram-bound screenshot streamer for headless browser mode. Bound to the
    // [BrowserScreenshotStreamer] interface so [BrowserController.streamScreenshotIfHeadless]
    // can resolve it lazily via Koin without taking a constructor dep — avoids a cycle
    // through TelegramBotClient → TelegramBotPreferences → ... → LocalTools → controller.
    single<me.rerere.rikkalaw.browser.BrowserScreenshotStreamer> {
        me.rerere.rikkalaw.data.telegram.TelegramBrowserScreenshotStreamer(get(), get(), get())
    }
    // Interactive-tool post-action screenshot streamer for headless mode (Telegram bot /
    // cron / sub-agent). Resolves lazily inside each interactive tool's execute lambda so
    // there's no DI cycle through LocalTools → ChatService → ... → TelegramBotClient.
    single<InteractiveToolStreamer> {
        me.rerere.rikkalaw.data.telegram.TelegramInteractiveToolStreamer(get(), get(), get(), get())
    }
    single { me.rerere.rikkalaw.data.preferences.ToolApprovalPreferences(get()) }
    // P2 — unified policy engine. Assembles the approval prefs snapshot (blacklist + mode)
    // and the token-budget read behind one interface so ChatService's isToolAutoApproved
    // and the check_token_usage tool consult the same decision point. Behaviour-preserving
    // port of the pre-P2 inline lambda / direct repo read.
    single<me.rerere.rikkalaw.data.policy.PolicyEngine> {
        me.rerere.rikkalaw.data.policy.DefaultPolicyEngine(
            approvalSnapshots = me.rerere.rikkalaw.data.policy.ToolApprovalSnapshotSource {
                get<me.rerere.rikkalaw.data.preferences.ToolApprovalPreferences>().snapshot()
            },
            budgetSnapshots = me.rerere.rikkalaw.data.policy.BudgetSnapshotSource { conversationId ->
                val settings = get<me.rerere.rikkalaw.data.datastore.SettingsStore>().settingsFlow.first()
                val assistant = settings.getCurrentAssistant()
                val repo = get<me.rerere.rikkalaw.data.repository.ConversationRepository>()
                val conv = conversationId?.let { repo.getConversationById(it) }
                    ?: repo.getRecentConversations(assistant.id, 1).firstOrNull()
                conv?.let {
                    me.rerere.rikkalaw.costguards.TokenBudgetTracker.snapshot(
                        it, assistant.tokenBudgetSoftCap, assistant.tokenBudgetHardCap,
                    )
                }
            },
        )
    }
    single {
        TelegramBotClient(
            tokenProvider = { runCatching { kotlinx.coroutines.runBlocking { get<TelegramBotPreferences>().current().token } }.getOrDefault("") },
            proxyConfigProvider = {
                runCatching {
                    kotlinx.coroutines.runBlocking { get<TelegramBotPreferences>().current() }
                }.getOrDefault(me.rerere.rikkalaw.data.telegram.TelegramBotConfig())
            },
        )
    }
    // Phase 24 — Telegram long-poll stall tracker. Shared singleton: TelegramBotService's
    // poll loop calls markUpdate() on every getUpdates; the in-service stall checker and
    // DoctorChecks read it. No cross-dependencies, so no DI-cycle risk.
    single { me.rerere.rikkalaw.data.telegram.TelegramPollStallTracker() }
    single { NotificationListenerPreferences(get()) }

    // Phase 13: External Automation Intent API
    single { me.rerere.rikkalaw.automation.ExternalAutomationConfig(get()) }
    single {
        me.rerere.rikkalaw.automation.ExternalAutomationDispatcher(
            context = get(),
            config = get(),
            chatService = get(),
            conversationRepo = get(),
            settingsStore = get(),
            appScope = get(),
            // Phase 24 — unified AgentRun ledger writer.
            agentRunRepo = get(),
        )
    }

    // Phase 14: Reliability bundle
    single { me.rerere.rikkalaw.reliability.GitHubReleaseChecker(get(), enabled = BuildConfig.UPDATE_CHECK_ENABLED) }
    single { me.rerere.rikkalaw.reliability.BugReportBuilder(get()) }

    // Phase 11: Sub-agents
    single { me.rerere.rikkalaw.subagent.SubAgentRegistry() }
    single {
        me.rerere.rikkalaw.subagent.SubAgentEngine(
            registry = get(),
            // chatService is resolved lazily inside SubAgentEngine to break the
            // ChatService→LocalTools→SubAgentEngine→ChatService cycle. See SubAgentEngine kdoc.
            conversationRepo = get(),
            settingsStore = get(),
            appScope = get(),
            // Phase 24 — unified AgentRun ledger writer. No DI cycle: AgentRunRepository
            // depends only on its DAO.
            agentRunRepo = get(),
            // P2-06b — the expert library, the source of truth for a dispatch's `agent` name.
            agentDefinitionRepository = get(),
            // P2-23 — read-only: only asked whether the configured archive folder still exists.
            folderRepository = get(),
            // P2-13 — read-only: the budget gate and the run usage read-back.
            usageLedger = get(),
        )
    }

    // Phase 16: Skill URL-import
    single {
        me.rerere.rikkalaw.skills.SkillUrlImporter(
            skillManager = get<me.rerere.rikkalaw.data.files.SkillManager>(),
        )
    }

    // Phase 19B: Skill isolation tester. Eager construction is safe here — ChatService
    // doesn't reach back into SkillTestRunner anywhere, so no DI cycle.
    single {
        me.rerere.rikkalaw.skills.SkillTestRunner(
            chatService = get(),
            skillManager = get(),
            conversationRepo = get(),
            settingsStore = get(),
        )
    }

    // Phase 18: JS skills (run_js + secrets store)
    single { me.rerere.rikkalaw.skills.js.JsSkillRunner(get()) }
    single { me.rerere.rikkalaw.skills.js.SkillSecretsStore(get()) }

    // T-07: named secrets a workflow action can reference as {{secret:NAME}} — keystore-backed
    // so the token never has to live inside the (plaintext, model-visible) workflow JSON.
    single { me.rerere.rikkalaw.workflow.secrets.WorkflowSecretsStore(get()) }
    single { me.rerere.rikkalaw.data.secrets.AgentSecretsStore(get()) }

    // Phase 12: Workflows
    single {
        me.rerere.rikkalaw.workflow.repository.WorkflowRepository(
            workflowDao = get<me.rerere.rikkalaw.data.db.AppDatabase>().workflowDao(),
            workflowRunDao = get<me.rerere.rikkalaw.data.db.AppDatabase>().workflowRunDao(),
        )
    }
    single { me.rerere.rikkalaw.workflow.condition.ContextProvider(get()) }
    single { me.rerere.rikkalaw.workflow.execution.WorkflowActionRunner() }
    single {
        me.rerere.rikkalaw.workflow.execution.WorkflowEngine(
            repository = get(),
            settingsStore = get(),
            contextProvider = get(),
            actionRunner = get(),
        ).also { engine ->
            // Bridge for the repo to notify the engine on delete so the engine's per-workflow
            // lock map doesn't leak. Lazy because both singletons have to exist first.
            get<me.rerere.rikkalaw.workflow.repository.WorkflowRepository>().bindEngine(engine)
        }
    }
    single {
        me.rerere.rikkalaw.workflow.trigger.TriggerRegistry(
            context = get(),
            appScope = get(),
            workflowRepository = get(),
        )
    }

    single { me.rerere.rikkalaw.data.keyboard.KeyboardApiClient(get()) }

    single {
        LocalTools(
            usageRecordDao = get(),
            agentRunRepository = get(),
            context = get(),
            eventBus = get(),
            cameraResultBuffer = get(),
            biometricResultBuffer = get(),
            scheduledJobRepository = get(),
            scheduledJobRunRepository = get(),
            cronJobScheduler = get(),
            settingsStore = get(),
            sshHostRepository = get(),
            agentSecretsStore = get(),
            telegramBotPreferences = get(),
            telegramBotClient = get(),
            notificationListenerPreferences = get(),
            mcpManager = get(),
            externalAutomationConfig = get(),
            gitHubReleaseChecker = get(),
            bugReportBuilder = get(),
            agentDefinitionRepository = get(),
            subAgentEngine = get(),
            subAgentRegistry = get(),
            conversationRepo = get(),
            workflowRepository = get(),
            workflowEngine = get(),
            skillUrlImporter = get(),
            skillManager = get(),
            jsSkillRunner = get(),
            skillSecretsStore = get(),
            browserPreferences = get(),
            termuxPreferences = get(),
            interactiveToolStreamer = get(),
            nfcResultBuffer = get(),
            safPickerResultBuffer = get(),
            storageVolumeGrantStore = get(),
            okHttpClient = get(),
            keyboardApiClient = get(),
            // P2-33 image generation tools
            providerManager = get(),
            filesManager = get(),
            genMediaRepository = get(),
            policyEngine = get(),
        )
    }

    single {
        AppScope()
    }

    single<EmojiData> {
        EmojiUtils.loadEmoji(get())
    }

    single {
        TTSManager(get())
    }

    single {
        SoundEffectPlayer(get())
    }

    // P4 (runtime extraction) — GenerationLoop lives in :runtime and takes its log sink
    // through the LoopLogSink interface, so Koin must be able to resolve that type too.
    // Bind the interface to the one AILoggingManager instance: the loop asks for the
    // interface, the developer page keeps asking for the concrete manager.
    single {
        AILoggingManager(get(), get())
    }
    single<me.rerere.rikkalaw.runtime.LoopLogSink> {
        get<me.rerere.rikkalaw.data.ai.AILoggingManager>()
    }

    single {
        WorkspaceTerminalSessionManager(get(), get())
    }

    // Phase 22A: Local-LLM on-device providers
    single { me.rerere.locallm.LocalRuntimePreferences(get()) }
    single { me.rerere.locallm.litert.LiteRtRuntime(get()) }
    single { me.rerere.llamacpp.LlamaCppRuntime() }

    single {
        ChatToolFactory(
            json = get(),
            memoryRepository = get(),
            memoryWriteGate = get(),
            conversationRepository = get(),
            localTools = get(),
            mcpManager = get(),
            skillManager = get(),
            workspaceRepository = get(),
            conversationIndex = get(),
        )
    }

    single {
        ChatService(
            context = get(),
            appScope = get(),
            appEventBus = get(),
            settingsStore = get(),
            conversationRepo = get(),
            memoryRepository = get(),
            factRepository = get(),
            factExtractor = get(),
            memoryLookup = get(),
            generationLoop = get(),
            translationHandler = get(),
            templateTransformer = get(),
            providerManager = get(),
            localTools = get(),
            chatToolFactory = get(),
            mcpManager = get(),
            filesManager = get(),
            skillManager = get(),
            policyEngine = get(),
            workspaceRepository = get(),
            folderRepository = get(),
            memoryIndex = get(),
            toolVectors = get(),
            libraryIndex = get(),
            conversationIndex = get(),
            missionEngine = get(),
            // Lambda, not an eager get(): MissionCreationService -> MissionLauncher -> RunService
            // -> ChatService would close a Koin construction cycle otherwise.
            missionCreationProvider = { get<me.rerere.rikkalaw.service.mission.MissionCreationService>() },
            // Batch I - tool-level hook; like MissionEngine, it is a singleton and does not participate in the construction loop.
            missionToolHooks = get(),
            runCheckpointRepository = get(),
            runOrchestrator = get(),
            subAgentRegistry = get(),
        )
    }

    single {
        WebServerManager(
            context = get(),
            appScope = get(),
            chatService = get(),
            conversationRepo = get(),
            folderRepo = get(),
            settingsStore = get(),
            filesManager = get()
        )
    }

    single {
        me.rerere.rikkalaw.ui.pages.setting.doctor.DoctorChecks(
            context = get(),
            settingsStore = get(),
            telegramPrefs = get(),
            workflowRepository = get(),
            scheduledJobRepository = get(),
            scheduledJobRunRepository = get(),
            conversationRepository = get(),
            database = get(),
            // Pass 3: surface the browser write-tools-enabled INFO row + profile-dir AutoFix.
            browserPreferences = get(),
            // Phase 25: surface the SAF granted-directories live count.
            storageVolumeGrantStore = get(),
            // LiteRT accelerator status row in the Doctor: shows the persisted backend
            // decision so a silent GPU -> CPU fallback is visible.
            localRuntimePreferences = get(),
            // Doctor refresh: skills.* and service.mcp_servers rows.
            skillManager = get(),
            mcpManager = get(),
            // P2-06b: the expert library behind the assistant.subagent_profiles row.
            agentDefinitionRepository = get(),
            // P4: Termux / Shizuku These two lines are changed to read the running instance registry, which has the same true value as the setting page and prompt word.
            instanceRegistry = get(),
        )
    }
}
