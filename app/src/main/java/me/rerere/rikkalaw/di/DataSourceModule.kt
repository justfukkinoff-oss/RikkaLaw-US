package me.rerere.rikkalaw.di

import me.rerere.rikkalaw.Brand
import android.content.Context
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.http.HttpHeaders
import io.pebbletemplates.pebble.PebbleEngine
import kotlinx.serialization.json.Json
import me.rerere.ai.provider.ProviderManager
import me.rerere.common.http.AcceptLanguageBuilder
import me.rerere.rikkalaw.BuildConfig
import me.rerere.rikkalaw.AppScope
import me.rerere.rikkalaw.data.ai.AIRequestInterceptor
import me.rerere.rikkalaw.data.ai.RequestLoggingInterceptor
import me.rerere.rikkalaw.data.mission.ArtifactsRepository
import me.rerere.rikkalaw.data.mission.MissionEngine
import me.rerere.rikkalaw.data.mission.MissionRepository
import me.rerere.rikkalaw.data.runevent.RunEventDao
import me.rerere.rikkalaw.data.runevent.RunEventRepository
import me.rerere.rikkalaw.data.ai.transformers.AssistantTemplateLoader
import me.rerere.rikkalaw.runtime.GenerationLoop
import me.rerere.rikkalaw.data.ai.TranslationHandler
import me.rerere.rikkalaw.data.ai.transformers.TemplateTransformer
import me.rerere.rikkalaw.data.api.HuggingFaceAPI
import me.rerere.rikkalaw.data.api.RikkaLawAPI
import me.rerere.rikkalaw.data.codex.CodexAccountRepository
import me.rerere.rikkalaw.data.codex.CodexCredentialStore
import me.rerere.rikkalaw.data.codex.CodexOAuthManager
import me.rerere.rikkalaw.data.codex.CodexProvider
import me.rerere.rikkalaw.data.grok.GrokAccountRepository
import me.rerere.rikkalaw.data.grok.GrokCredentialStore
import me.rerere.rikkalaw.data.grok.GrokOAuthManager
import me.rerere.rikkalaw.data.gemini.GeminiAccountRepository
import me.rerere.rikkalaw.data.gemini.GeminiCredentialStore
import me.rerere.rikkalaw.data.gemini.GeminiOAuthManager
import me.rerere.rikkalaw.data.gemini.GeminiProvider
import me.rerere.rikkalaw.data.grok.GrokProvider
import me.rerere.rikkalaw.data.datastore.SettingsStore
import me.rerere.rikkalaw.data.sync.BackupManager
import me.rerere.rikkalaw.data.db.AppDatabaseFactory
import me.rerere.rikkalaw.data.db.AppDatabase
import me.rerere.rikkalaw.data.db.fts.MessageFtsManager
import me.rerere.rikkalaw.data.ai.mcp.McpManager
import me.rerere.rikkalaw.data.agentrun.AgentRunBootRecovery
import me.rerere.rikkalaw.data.agentrun.AgentRunRepository
import me.rerere.rikkalaw.data.ai.OrphanedReasoningRecovery
import me.rerere.rikkalaw.data.network.SettingsProxySelector
import me.rerere.rikkalaw.data.network.SettingsProxyAuthenticator
import me.rerere.rikkalaw.data.network.SettingsSocks5Authenticator
import me.rerere.rikkalaw.data.sync.webdav.WebDavSync
import me.rerere.search.SearchService
import me.rerere.rikkalaw.data.sync.S3Sync
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import org.koin.dsl.module
import org.koin.core.qualifier.named
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import me.rerere.rikkalaw.data.agentdef.AgentDefinitionDatabase
import me.rerere.rikkalaw.data.agentdef.AgentDefinitionDatabaseFactory
import me.rerere.rikkalaw.data.agentdef.AgentDefinitionRepository
import me.rerere.rikkalaw.data.agentdef.DefaultExpertRecord
import me.rerere.rikkalaw.data.usage.UsageLedger
import me.rerere.rikkalaw.data.usage.UsageLedgerDatabase
import me.rerere.rikkalaw.data.usage.UsageLedgerDatabaseFactory
import me.rerere.rikkalaw.data.usage.decorateForUsage

val dataSourceModule = module {
    single {
        SettingsStore(context = get(), scope = get())
    }

    single {
        val context: Context = get()
        AppDatabaseFactory.create(context)
    }

     // P2-11c - the usage ledger lives in its own database file (see UsageLedgerDatabase for
     // why), so a telemetry retention sweep can never touch the chat database.
    single { UsageLedgerDatabaseFactory.create(context = get()) }
    single { get<UsageLedgerDatabase>().usageRecordDao() }
    single { UsageLedger(get()) }

     // RikkaLaw - the vector index also lives in its own database file (see VectorIndexDatabase for
     // why). Every row in it is derivable from a document plus an embedding model, so it is a
     // cache rather than user data: it must never sit on the main database's upgrade path, and
     // forgetting it is just deleting the file.
    single { me.rerere.rikkalaw.data.vector.VectorIndexDatabaseFactory.create(context = get()) }
    single { me.rerere.rikkalaw.data.vector.VectorIndexStore(database = get()) }

     // The embedder is resolved from what is installed, lazily, so nothing here has to know
     // whether the user ever downloaded a model.
    single {
        val appContext: Context = get()
        val settings: SettingsStore = get()
        me.rerere.rikkalaw.data.vector.EmbeddingService(
             // Both runtime directories, not `local-models/` itself: downloads and imports write
             // into `local-models/llamacpp/` or `local-models/litert/`, so listing the root found
             // only the two subdirectories and no model was ever seen. EmbeddingModelFiles is the
             // one place this is spelled out, and its test pins it to ModelInstall's directories.
            modelDirs = { me.rerere.rikkalaw.data.vector.EmbeddingModelFiles.dirs(appContext) },
             // The LiteRT-LM engine, for a `.litertlm`. CPU by default: the GPU path is faster on
             // this hardware but not bit-identical to the CPU one (cosine 0.9997 on a 768-wide
             // vector), and an index has to be built with one accelerator throughout or the same
             // text would score slightly differently depending on when it was indexed.
            litert = me.rerere.locallm.litert.LitertLmEmbedder(
                nativeLibraryDir = { appContext.applicationInfo.nativeLibraryDir },
                cacheDir = {
                    java.io.File(appContext.cacheDir, "litert-embed").apply { mkdirs() }.absolutePath
                },
            ),
             // Read per load, so a switch takes effect on the next round of indexing rather than the
             // next launch. Null is the honest default: the user has not chosen, and what to do then
             // depends on the model - GPU for one that embeds images, CPU otherwise. See
             // EmbeddingAcceleratorRules.
            configuredGpu = { settings.settingsFlow.value.embeddingUseGpu },
             // 0 means "whatever the catalogue curates"; anything else is the user's window.
            configuredSignature = {
                settings.settingsFlow.value.embeddingSignature.takeIf { it > 0 }
            },
            configuredFileName = {
                settings.settingsFlow.value.embeddingModelFile.takeIf { it.isNotBlank() }
            },
             // The cloud backend is decided per call rather than captured, so a model picked in the
             // settings screen is in effect on the next round of indexing instead of the next
             // launch. Null - what the backend answers while it is local, or while the chosen model
             // cannot be called - leaves the local file in charge, which is the behaviour this had
             // before a cloud backend existed.
            cloudChoice = {
                me.rerere.rikkalaw.data.vector.EmbeddingReadiness.cloudModel(
                    settings.settingsFlow.value,
                )
            },
            cloud = me.rerere.rikkalaw.data.vector.CloudEmbeddingClient(
                client = get(),
                providers = { settings.settingsFlow.value.providers },
            ),
        )
    }
    single {
        me.rerere.rikkalaw.data.vector.MemoryVectorSource(
            store = get(),
            embeddings = get(),
        )
    }
     // Runs the index in the background. Given the app's own scope: the index outlives any one
     // conversation, and a sync that a closed screen would cancel is a sync that never finishes.
    single {
        me.rerere.rikkalaw.data.vector.MemoryIndexCoordinator(
            scope = get<me.rerere.rikkalaw.AppScope>(),
            embeddings = get(),
            source = get(),
            workspaceRepository = get(),
            settingsStore = get(),
        )
    }

     // P4-01 — the file library: the same store, a different source. Given the app scope for the
     // same reason the memory index is: a round over a large directory must outlive the screen that
     // triggered it.
    single {
        val settingsStore: SettingsStore = get()
        me.rerere.rikkalaw.data.vector.WorkspaceLibrarySource(
            store = get(),
            embeddings = get(),
             // Which library directories this workspace still has assistants pointing at. The source
             // deletes only sources that are not in this set, so two assistants with different
             // directories stop wiping each other's index.
            liveDirsOf = { workspaceId ->
                settingsStore.settingsFlow.value.assistants
                    .filter { assistant ->
                        assistant.libraryEnabled && assistant.workspaceId?.toString() == workspaceId
                    }
                    .mapNotNull { assistant ->
                        val raw = assistant.libraryDir.trim()
                        if (raw.isEmpty()) {
                            me.rerere.rikkalaw.data.vector.WorkspaceLibraryRules.DEFAULT_DIR
                        } else {
                            me.rerere.rikkalaw.data.ai.tools.ColdMemoryRules.normalizeDir(raw)
                        }
                    }
                    .toSet()
            },
        )
    }
    single {
        val appContext: Context = get()
        val settingsStore: SettingsStore = get()
        me.rerere.rikkalaw.data.vector.LibraryIndexCoordinator(
            scope = get<me.rerere.rikkalaw.AppScope>(),
            embeddings = get(),
            source = get(),
            workspaceRepository = get(),
             // Describing an image is a request to somebody else's server, so it goes through a
             // class that owns the user's permission for it, the model choice and the remembering;
             // the coordinator only decides when a picture is worth asking about.
            visionSummary = me.rerere.rikkalaw.data.ai.LibraryImageVision(
                settingsStore = settingsStore,
                cache = me.rerere.rikkalaw.data.vector.ImageSummaryCache(appContext),
            )::describe,
             // Read per round, so flipping the switch applies to the next sync rather than the next
             // launch. Default on: a vision embedding model indexes a picture better than anything
             // that first turns it into words.
            nativeImagesEnabled = {
                settingsStore.settingsFlow.value.embeddingNativeImages
            },
        )
    }

     // P5 — history search. One source for every conversation (the keyword index it replaces was
     // never per-assistant either), and a coordinator that shares the app scope for the same reason
     // the others do: a sweep over a year of chat must outlive the screen that started it.
    single {
        me.rerere.rikkalaw.data.vector.ConversationVectorSource(
            store = get(),
            embeddings = get(),
        )
    }
    single {
        me.rerere.rikkalaw.data.vector.ConversationIndexCoordinator(
            scope = get<me.rerere.rikkalaw.AppScope>(),
            embeddings = get(),
            source = get(),
            conversationRepository = get(),
        )
    }

     // P3-02 - the tool catalogue's vectors, in memory only: a tool's vector is derivable from its
     // name and description, and the catalogue changes with the MCP connections rather than with
     // the conversation. Given the app scope for the same reason the memory index is: a catalogue
     // is not owned by a screen, and a prewarm cancelled by a closed conversation would be a
     // prewarm that never finishes.
    single {
        me.rerere.rikkalaw.data.vector.ToolVectorIndex(
            embeddings = get(),
            scope = get<me.rerere.rikkalaw.AppScope>(),
        )
    }

     // P2-06 - the expert library also lives in its own database file (see
     // AgentDefinitionDatabase for why). Unlike the usage ledger this holds USER data, so a
     // future shape change ships a real migration rather than dropping and recreating the
     // file. Nothing in the expert path joins against the chat database.
    single { AgentDefinitionDatabaseFactory.create(context = get()) }
    single { get<AgentDefinitionDatabase>().agentDefinitionDao() }
    single { DefaultExpertRecord(context = get()) }
    single { AgentDefinitionRepository(dao = get(), appScope = get(), defaultExpertRecord = get()) }

    single {
        AssistantTemplateLoader(settingsStore = get())
    }

    single {
        PebbleEngine.Builder()
            .loader(get<AssistantTemplateLoader>())
            .defaultLocale(Locale.getDefault())
            .autoEscaping(false)
            .build()
    }

    single { TemplateTransformer(engine = get(), settingsStore = get()) }

    single {
        get<AppDatabase>().conversationDao()
    }

    single {
        get<AppDatabase>().conversationCompactionDao()
    }

    single {
        get<AppDatabase>().memoryDao()
    }

    single {
        get<AppDatabase>().memoryFactDao()
    }

    single {
        get<AppDatabase>().genMediaDao()
    }

    single {
        get<AppDatabase>().messageNodeDao()
    }

    single {
        get<AppDatabase>().managedFileDao()
    }

    single {
        get<AppDatabase>().favoriteDao()
    }

    single {
        get<AppDatabase>().workspaceDao()
    }

    single {
        get<AppDatabase>().folderDao()
    }

    single {
        MessageFtsManager(get())
    }

     // Phase 24 — unified AgentRun ledger. DAO + the single shared writer/reader + the
     // boot-recovery sweep. AgentRunRepository has no cross-dependencies (only the DAO), so
     // there is no DI-cycle risk here.
    single { get<AppDatabase>().agentRunDao() }
    single { AgentRunRepository(get()) }
     // P5 — durable run breakpoints. DAO + single writer; written from the generation loop's
     // per-step hook and read by boot recovery.
    single { get<AppDatabase>().runCheckpointDao() }
    single { me.rerere.rikkalaw.data.agentrun.RunCheckpointRepository(get(), get()) }
     // P6 — parallel child runs. RunService is resolved through a lambda at dispatch time:
     // RunService is backed by ChatService, which takes this orchestrator to build the
     // `mission_dispatch` tool, so holding the instance eagerly would close a DI cycle.
    single {
        me.rerere.rikkalaw.service.run.RunOrchestrator(
            runServiceProvider = { get<me.rerere.rikkalaw.service.run.RunService>() },
            runEventRepository = get(),
        )
    }
    single {
        me.rerere.rikkalaw.data.agentrun.RunResumeCoordinator(
            agentRunRepository = get(),
            checkpointRepository = get(),
            conversationRepository = get(),
            runService = get(),
            runEventRepository = get(),
            missionRepository = get(),
        )
    }

     // Workbench: mission ledger + engine. The engine tracks conversation-bound missions,
     // records artifacts written by file tools, and mirrors sub-agent state into the timeline.
    single { get<AppDatabase>().missionDao() }
    single { MissionRepository(get(), get()) }
     // Batch 1 — delivery loop projections (read-only; no schema change).
    single { ArtifactsRepository(get(), get()) }
     // P1 — Run Event Journal: the unified append-only event stream for agent execution.
     // The repository is the single shared writer (monotonic timestamps + scope retention);
     // see RunEventRepository. Best-effort writes, never breaks execution.
    single { get<AppDatabase>().runEventDao() }
    single { RunEventRepository(get()) }
    single { MissionEngine(repository = get(), runEventRepository = get(), subAgentRegistry = get(), appScope = get<AppScope>()) }
     // Batch A — mission runtime launcher: turns a mission row into an execution run (create /
     // continue rounds). assistantResolver: mission.assistantId when parseable and still
     // present, else the currently selected assistant, else the first assistant. The settings
     // snapshot is read once per launch so a mid-session assistant switch is picked up.
     // Batch F - round snapshot: application private directory, metadata in index.json (no schema migration required).
    single {
        me.rerere.rikkalaw.data.mission.MissionSnapshotStore(
            baseDir = java.io.File(get<Context>().filesDir, "mission_snapshots"),
        )
    }
     // Batch F - Check command (hook): Run in the shell of the task workspace, in the same environment as the model's own shell tool.
     // Batch H - shell export is independent into single: acceptance judgment (MissionAcceptanceVerifier) ​​and hook share the same one
     // Execution environment to avoid two sets of "the world seen by the model" and "the world seen by the acceptance".
    single<me.rerere.rikkalaw.service.mission.MissionHookShell> {
        val ws = get<me.rerere.rikkalaw.data.repository.WorkspaceRepository>()
        me.rerere.rikkalaw.service.mission.MissionHookShell { workspaceId, command, timeoutMs ->
            val result = ws.executeCommand(workspaceId, command, timeoutMillis = timeoutMs)
            me.rerere.rikkalaw.service.mission.HookResult(
                exitCode = result.exitCode,
                stdout = result.stdout,
                stderr = result.stderr,
                timedOut = result.timedOut,
                 // When Rootfs is not installed or proot is missing, the Runner does not throw an exception and just returns 127. It must be translated here into
                 // error, otherwise hook and acceptance will treat it as "the command ran and the exit code was non-0" = the work is unqualified:
                 // Every acceptance check on the "Task Workspace" automatically created by default fails, and the task is never completed.
                error = result.stderr.ifBlank { "shell unavailable" }.takeIf { result.infraFailure },
            )
        }
    }
    single {
        me.rerere.rikkalaw.service.mission.MissionHookExecutor(
            shell = get<me.rerere.rikkalaw.service.mission.MissionHookShell>(),
        )
    }
    single {
        me.rerere.rikkalaw.service.mission.MissionAcceptanceVerifier(
            shell = get<me.rerere.rikkalaw.service.mission.MissionHookShell>(),
        )
    }
     // Batch I - Task fork: new workspace + copy FILES + run MissionCreationService to create tasks.
    single {
        me.rerere.rikkalaw.service.mission.MissionForkService(
            missionRepository = get(),
            workspaceRepository = get(),
            creationService = get(),
            runEventRepository = get(),
        )
    }
     // Batch I - Tool-level hooks (PreToolUse/PostToolUse): only takes effect on task sessions.
    single {
        me.rerere.rikkalaw.service.mission.MissionToolHooks(
            missionRepository = get(),
            runEventRepository = get(),
            executor = get(),
        )
    }
    single {
        val settingsStore = get<SettingsStore>()
        val workspaceRepository = get<me.rerere.rikkalaw.data.repository.WorkspaceRepository>()
        val appContext = get<Context>()
        me.rerere.rikkalaw.service.mission.MissionLauncher(
            missionRepository = get(),
            runService = get(),
            runEventRepository = get(),
            assistantResolver = { rawId ->
                val settings = settingsStore.settingsFlow.value
                val parsed = rawId?.let { r -> runCatching { kotlin.uuid.Uuid.parse(r) }.getOrNull() }
                parsed?.takeIf { id -> settings.assistants.any { it.id == id } }
                    ?: settings.assistantId.takeIf { id -> settings.assistants.any { it.id == id } }
                    ?: settings.assistants.firstOrNull()?.id
            },
             // Batch C — workflow documents live in the mission workspace's FILES area,
             // `.md under workflows/`. Reading is best-effort: a missing file degrades to a
             // warning line in the prompt, never a failed launch.
            workflowSource = object : me.rerere.rikkalaw.service.mission.MissionWorkflowSource {
                override suspend fun list(workspaceId: String): List<String> = runCatching {
                    workspaceRepository.listFiles(
                        id = workspaceId,
                        area = me.rerere.workspace.WorkspaceStorageArea.FILES,
                        path = me.rerere.rikkalaw.service.mission.WORKFLOW_DIR,
                    )
                        .filter { !it.isDirectory && it.name.endsWith(".md", ignoreCase = true) }
                        .map { it.name }
                        .sorted()
                }.getOrDefault(emptyList())

                override suspend fun read(workspaceId: String, path: String): String? =
                    runCatching { workspaceRepository.readText(workspaceId, path) }.getOrNull()
            },
             // Batch E — drives the end of the headless round (RUN_FINISHED is the supervisor's main event source).
            appScope = get<AppScope>(),
             // Batch F - Cross-round status file: injected in each round; if not read, it is null (not blocking startup).
            stateSource = me.rerere.rikkalaw.service.mission.MissionStateSource { workspaceId ->
                runCatching {
                    workspaceRepository.readText(
                        workspaceId,
                        me.rerere.rikkalaw.data.mission.MissionTaskState.PATH,
                    )
                }.getOrNull()
            },
            snapshotStore = get(),
            workspaceFiles = me.rerere.rikkalaw.service.mission.MissionWorkspaceFiles { workspaceId ->
                runCatching { workspaceRepository.filesDir(workspaceId) }.getOrNull()
            },
             // Batch H - Light up the task front desk service at the start of each round (the empty window between wheels must also be protected by the front desk).
            onRoundStarted = { missionId, label ->
                me.rerere.rikkalaw.service.mission.MissionForegroundService
                    .start(appContext, missionId, label)
            },
        )
    }
     // One creation path for human- and model-started missions: workspace provisioning, workflow
     // seeding, workflow resolution, row creation, optional first launch.
    single {
        me.rerere.rikkalaw.service.mission.MissionCreationService(
            missionRepository = get(),
            workspaceRepository = get(),
            missionLauncher = get(),
        )
    }
     // Batch 4 - Quest to source dialogue echo. Use the answer=false channel of ChatService (only messages will be dropped, not generated).
    single {
        val chatService = get<me.rerere.rikkalaw.service.ChatService>()
        me.rerere.rikkalaw.service.mission.MissionConversationEcho(
            post = { conversationId, text ->
                chatService.sendMessage(
                    conversationId = kotlin.uuid.Uuid.parse(conversationId),
                    content = listOf(me.rerere.ai.ui.UIMessagePart.Text(text)),
                    answer = false,
                    origin = me.rerere.ai.ui.MessageOrigin.APP_REPORT,
                )
            },
        )
    }
     // Batch 4 - Shared path for creating tasks: both the workbench creation table and the "Start Task" in the session go here.
    single {
        me.rerere.rikkalaw.ui.pages.workbench.MissionDraftExecutor(
            missionRepository = get(),
            missionCreation = get(),
            missionLauncher = get(),
            conversationRepository = get(),
            echo = get(),
        )
    }
     // Batch A — mission supervisor: subscribes to run-finished journal events and
     // runs the boot orphan scan (started from RikkaLawApp). Probes bridge to the real
     // repositories; notify bridges to NotificationUtil on a dedicated channel ("Task",
     // "rikkalaw_missions") so completion / parking pushes do not ride the cron channel.
    single {
        val agentRunRepository = get<AgentRunRepository>()
        val conversationRepository = get<me.rerere.rikkalaw.data.repository.ConversationRepository>()
        val usageRecordDao = get<me.rerere.rikkalaw.data.usage.UsageRecordDao>()
        val appContext = get<Context>()
        me.rerere.rikkalaw.service.mission.MissionSupervisor(
            missionRepository = get(),
            launcher = get(),
            runEventRepository = get(),
            runStatusProbe = me.rerere.rikkalaw.service.mission.MissionSupervisor.RunStatusProbe { runId ->
                runCatching { agentRunRepository.getById(runId)?.status }.getOrNull()
            },
            runKindProbe = { runId ->
                runCatching { agentRunRepository.getById(runId)?.kind }.getOrNull()
            },
            conversationProbe = object : me.rerere.rikkalaw.service.mission.MissionSupervisor.MissionConversationProbe {
                override suspend fun userSpokeLast(conversationId: String): Boolean {
                    val conversation = runCatching {
                        conversationRepository.getConversationById(kotlin.uuid.Uuid.parse(conversationId))
                    }.getOrNull() ?: return false
                    return conversation.currentMessages.lastOrNull()?.role == me.rerere.ai.core.MessageRole.USER
                }

                override suspend fun lastAssistantText(conversationId: String): String? = runCatching {
                    conversationRepository.getConversationById(kotlin.uuid.Uuid.parse(conversationId))
                        ?.currentMessages
                        ?.lastOrNull { it.role == me.rerere.ai.core.MessageRole.ASSISTANT }
                        ?.toText()
                        ?.trim()
                        ?.takeIf { it.isNotEmpty() }
                }.getOrNull()
            },
            notify = { title, content ->
                runCatching {
                    val nm = appContext.getSystemService(android.app.NotificationManager::class.java)
                    if (nm.getNotificationChannel("rikkalaw_missions") == null) {
                        nm.createNotificationChannel(
                            android.app.NotificationChannel(
                                "rikkalaw_missions",
                                "Task",
                                android.app.NotificationManager.IMPORTANCE_DEFAULT,
                            )
                        )
                    }
                    me.rerere.rikkalaw.utils.NotificationUtil.notify(
                        context = appContext,
                        channelId = "rikkalaw_missions",
                        notificationId = title.hashCode(),
                    ) {
                        this.title = title
                        this.content = content
                        useBigTextStyle = true
                        autoCancel = true
                    }
                }
            },
            appScope = get<AppScope>(),
             // Token breaker: everything billed under the mission's execution conversation.
             // The probe is a suspend lambda, so it runs on the supervisor's coroutine.
            tokenProbe = { conversationId ->
                 // Batch H — Net consumption semantics: input tokens on cache hits are not counted in the task budget (see
                 // annotation for UsageRecordDao.billableTokensForConversation).
                usageRecordDao.billableTokensForConversation(conversationId)
            },
             // Batch F — Check command + status file comparison.
            hookExecutor = get(),
            stateSource = me.rerere.rikkalaw.service.mission.MissionStateSource { workspaceId ->
                runCatching {
                    get<me.rerere.rikkalaw.data.repository.WorkspaceRepository>().readText(
                        workspaceId,
                        me.rerere.rikkalaw.data.mission.MissionTaskState.PATH,
                    )
                }.getOrNull()
            },
             // Batch H - Run structured acceptance (machine judgment) before completion, and then run the inspection command.
            acceptanceVerifier = get(),
             // Batch H - Remove your own front desk service registration at the end of the task.
            onMissionIdle = { missionId ->
                me.rerere.rikkalaw.service.mission.MissionForegroundService
                    .stop(appContext, missionId)
            },
             // Batch 4 - When the task is settled, return a sentence to the source dialogue (tasks without sources are returned directly within echo).
            onSettled = { mission, status, summary ->
                get<me.rerere.rikkalaw.service.mission.MissionConversationEcho>()
                    .onSettled(mission, status, summary)
            },
        )
    }
     // Batch B — mission scheduler (Start mode: timed/triggered). Owns the single instance of the
     // reused trigger families; observes armed missions, gates every fire and launches a
     // round through MissionLauncher. Started from RikkaLawApp.
    single {
        val appContext = get<Context>()
        me.rerere.rikkalaw.service.mission.MissionScheduler(
            context = appContext,
            appScope = get<AppScope>(),
            missionRepository = get(),
            launcher = get(),
            runEventRepository = get(),
            notify = { title, content ->
                runCatching {
                    val nm = appContext.getSystemService(android.app.NotificationManager::class.java)
                    if (nm.getNotificationChannel("rikkalaw_missions") == null) {
                        nm.createNotificationChannel(
                            android.app.NotificationChannel(
                                "rikkalaw_missions",
                                "Task",
                                android.app.NotificationManager.IMPORTANCE_DEFAULT,
                            )
                        )
                    }
                    me.rerere.rikkalaw.utils.NotificationUtil.notify(
                        context = appContext,
                        channelId = "rikkalaw_missions",
                        notificationId = title.hashCode(),
                    ) {
                        this.title = title
                        this.content = content
                        useBigTextStyle = true
                        autoCancel = true
                    }
                }
            },
        )
    }
     // P3 — RunService: the surface-facing run contract. This ChatService-backed facade is
     // the P3 implementation; P4 swaps in a conversation-free runtime without call sites
     // noticing. Cron submits through this; Telegram follows when the streaming surface lands.
    single<me.rerere.rikkalaw.service.run.RunService> {
        me.rerere.rikkalaw.service.run.ChatServiceRunService(
            chatService = get(),
            conversationRepo = get(),
            runEventRepository = get(),
            agentRunRepository = get(),
            checkpointRepository = get(),
        )
    }
    single {
         // Capture the coordinator instance rather than resolving it inside the lambda: the
         // lambda outlives this provider expression and must not depend on the DSL scope.
        val coordinator = get<me.rerere.rikkalaw.data.agentrun.RunResumeCoordinator>()
        AgentRunBootRecovery(
            liveRunIds = {
                me.rerere.rikkalaw.service.run.ConversationRunRegistry.activeRunIds()
            },
            context = get(),
            repository = get(),
            resume = coordinator::tryResume,
        )
    }
    single {
        OrphanedReasoningRecovery(
            conversationDAO = get<AppDatabase>().conversationDao(),
            messageNodeDAO = get<AppDatabase>().messageNodeDao(),
        )
    }

    single { McpManager(settingsStore = get(), appScope = get(), filesManager = get()) }

    single {
        GenerationLoop(
             // P4 — all Android effects go through the host bridge; repositories reach the
             // loop through the gateway adapters, never as themselves.
            host = me.rerere.rikkalaw.service.AndroidLoopHostBridge(get()),
            providerManager = get(),
            json = get(),
            memoryRepo = me.rerere.rikkalaw.data.ai.MemoryGatewayAdapter(get(), get()),
            conversationRepo = me.rerere.rikkalaw.data.ai.RecentChatsProviderAdapter(get()),
            aiLoggingManager = get(),
            systemPromptBuilder = get(),
        )
    }

    single { me.rerere.rikkalaw.runtime.SystemPromptBuilder() }

    single {
        TranslationHandler(providerManager = get())
    }

    single<OkHttpClient> {
        val settingsStore: SettingsStore = get()
        val acceptLang = AcceptLanguageBuilder.fromAndroid(get())
            .build()
        java.net.Authenticator.setDefault(SettingsSocks5Authenticator(settingsStore))
        val initialNetworkSetting = settingsStore.settingsFlow.value.networkSetting
        val appliedProxySetting = AtomicReference(
            Triple(
                initialNetworkSetting.proxyUrl,
                initialNetworkSetting.proxyUsername,
                initialNetworkSetting.proxyPassword,
            )
        )
        lateinit var client: OkHttpClient
        client = OkHttpClient.Builder()
            .proxySelector(SettingsProxySelector(settingsStore))
            .proxyAuthenticator(SettingsProxyAuthenticator(settingsStore))
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.MINUTES)
            .writeTimeout(120, TimeUnit.SECONDS)
             // HTTP/2 keepalive. Without it a half-open socket (app backgrounded across a network
             // change, OEM freeze, or a peer that vanishes without a FIN) is invisible: readTimeout
             // only bounds the gap BETWEEN bytes, so a stream that goes quiet can hang for the full
             // 10 minutes with the UI stuck on "thinking". A PING every 30s makes OkHttp tear the
             // dead connection down promptly, which surfaces as an ordinary stream failure the
             // retry policy can recover (see StreamFirstOutputWatchdog for the HTTP/1.1 / silent
             // -server case). HTTP/1.1 connections simply ignore pingInterval.
            .pingInterval(30, TimeUnit.SECONDS)
            .followSslRedirects(true)
            .followRedirects(true)
            .retryOnConnectionFailure(true)
             // This one client carries EVERY conversation, cron job, workflow and sub-agent. OkHttp
             // caps concurrent requests PER HOST at 5 by default, and a streamed reply holds its
             // slot for the whole turn (tens of seconds to minutes). With several chats - or one
             // chat that fanned out to several sub-agents - streaming to the same provider host at
             // once, request #6 onwards sat in OkHttp's queue having sent ZERO bytes: the UI showed
             // "thinking..." indefinitely, nothing appeared in logcat, and it read exactly like a
             // hang (see the multi-agent concurrency reports). Raise both ceilings so the bound is
             // the provider's own limit - which answers 429 promptly and visibly - instead of our
             // transport queue.
            .dispatcher(HttpConcurrency.dispatcher())
            .addInterceptor { chain ->
                val networkSetting = settingsStore.settingsFlow.value.networkSetting
                val currentProxySetting = Triple(
                    networkSetting.proxyUrl,
                    networkSetting.proxyUsername,
                    networkSetting.proxyPassword,
                )
                if (appliedProxySetting.getAndSet(currentProxySetting) != currentProxySetting) {
                    client.connectionPool.evictAll()
                }

                val originalRequest = chain.request()
                val requestBuilder = originalRequest.newBuilder()
                    .addHeader(HttpHeaders.AcceptLanguage, acceptLang)

                if (originalRequest.header(HttpHeaders.UserAgent) == null) {
                    val userAgent = settingsStore.settingsFlow.value.networkSetting.userAgent
                        .trim()
                        .ifEmpty { "${Brand.NAME}-Android/${BuildConfig.VERSION_NAME}" }
                    requestBuilder.addHeader(HttpHeaders.UserAgent, userAgent)
                }

                chain.proceed(requestBuilder.build())
            }
            .addNetworkInterceptor { chain ->
                val request = chain.request()
                val contentTypeHeader = request.header("Content-Type")
                if (
                    contentTypeHeader != null &&
                    contentTypeHeader.contains(";") &&
                    contentTypeHeader.substringBefore(";").trim().equals("application/json", ignoreCase = true)
                ) {
                    chain.proceed(
                        request.newBuilder()
                            .header("Content-Type", contentTypeHeader.substringBefore(";").trim())
                            .build()
                    )
                } else {
                    chain.proceed(request)
                }
            }
            .addNetworkInterceptor(RequestLoggingInterceptor())
            .addInterceptor(AIRequestInterceptor())
            .apply {
                 // HEADERS-level logging prints Authorization: Bearer <api-key> to logcat.
                 // Debug-only so release builds never leak provider keys to logcat.
                if (BuildConfig.DEBUG) {
                    addInterceptor(HttpLoggingInterceptor().apply {
                        level = HttpLoggingInterceptor.Level.HEADERS
                    })
                }
            }
            .build().also { SearchService.init(it, get()) }
        client
    }

    single<OkHttpClient>(named("rikkalaw")) {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .followSslRedirects(true)
            .followRedirects(true)
            .retryOnConnectionFailure(true)
            .build()
    }

    single<OkHttpClient>(named("codex")) {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.MINUTES)
            .writeTimeout(120, TimeUnit.SECONDS)
            .followSslRedirects(true)
            .followRedirects(true)
            .retryOnConnectionFailure(true)
            .build()
    }

    single<OkHttpClient>(named("grok")) {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.MINUTES)
            .writeTimeout(120, TimeUnit.SECONDS)
            .followSslRedirects(true)
            .followRedirects(true)
            .retryOnConnectionFailure(true)
            .build()
    }

    single<OkHttpClient>(named("gemini")) {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.MINUTES)
            .writeTimeout(120, TimeUnit.SECONDS)
            .followSslRedirects(true)
            .followRedirects(true)
            .retryOnConnectionFailure(true)
            .build()
    }

    single {
        GrokAccountRepository(
            store = GrokCredentialStore(context = get(), json = get()),
            client = get(named("grok")),
            json = get(),
        )
    }

    single {
        GrokOAuthManager(
            context = get(),
            scope = get<AppScope>(),
            client = get(named("grok")),
            repository = get(),
            json = get(),
        )
    }

    single {
        GeminiAccountRepository(
            store = GeminiCredentialStore(context = get(), json = get()),
            client = get(named("gemini")),
            json = get(),
        )
    }

    single {
        GeminiOAuthManager(
            context = get(),
            scope = get<AppScope>(),
            client = get(named("gemini")),
            repository = get(),
        )
    }

    single {
        HuggingFaceAPI.create(get())
    }

    single {
        CodexAccountRepository(
            store = CodexCredentialStore(context = get(), json = get()),
            client = get(named("codex")),
            json = get(),
        )
    }

    single {
        CodexOAuthManager(
            context = get(),
            scope = get<AppScope>(),
            client = get(named("codex")),
            repository = get(),
        )
    }

    single {
        val settingsStore: me.rerere.rikkalaw.data.datastore.SettingsStore = get()
        val codexRepository: CodexAccountRepository = get()
        val json: Json = get()
        val usageLedger: UsageLedger = get()
        ProviderManager(client = get(), context = get()).also { pm ->
             // P2-11c2 - every provider handed out gets wrapped, so each model round trip
             // writes one ledger row. Installed on the raw accessor so both getProvider and
             // getProviderByType are covered exactly once.
            pm.providerDecorator = { provider -> decorateForUsage(provider, usageLedger) }
            pm.registerProvider(
                "local_litert",
                me.rerere.locallm.litert.LiteRtProvider(
                    context = get(),
                    runtime = get(),
                    prefs = get(),
                    settingsUpdater = { transform ->
                        settingsStore.update { old -> old.copy(providers = transform(old.providers)) }
                    },
                ),
            )
            pm.registerProvider(
                "local_llamacpp",
                me.rerere.llamacpp.LlamaCppProvider(
                    context = get(),
                    runtime = get(),
                    prefs = get(),
                ),
            )
            pm.registerProvider(
                "codex",
                CodexProvider(
                    client = get(named("codex")),
                    repository = codexRepository,
                    json = json,
                    scope = get(),
                )
            )
            pm.registerProvider(
                "grok",
                GrokProvider(
                    client = get(named("grok")),
                    repository = get<GrokAccountRepository>(),
                    json = json,
                    scope = get(),
                )
            )
            pm.registerProvider(
                "gemini_oauth",
                GeminiProvider(
                    client = get(named("gemini")),
                    repository = get<GeminiAccountRepository>(),
                    json = json,
                )
            )
        }
    }

    single { BackupManager(context = get(), database = get(), settingsStore = get(), json = get()) }

    single {
        WebDavSync(
            backupManager = get(),
            context = get(),
            httpClient = get()
        )
    }

    single<HttpClient> {
        HttpClient(OkHttp) {
            engine {
                config {
                    connectTimeout(20, TimeUnit.SECONDS)
                    readTimeout(10, TimeUnit.MINUTES)
                    writeTimeout(120, TimeUnit.SECONDS)
                    followSslRedirects(true)
                    followRedirects(true)
                    retryOnConnectionFailure(true)
                }
            }
        }
    }

    single {
        S3Sync(
            backupManager = get(),
            context = get(),
            httpClient = get()
        )
    }

    single<Retrofit> {
        Retrofit.Builder()
            .baseUrl("https://api.rikka-ai.com")
            .addConverterFactory(get<Json>().asConverterFactory("application/json; charset=UTF8".toMediaType()))
            .build()
    }

    single<RikkaLawAPI> {
        get<Retrofit>().create(RikkaLawAPI::class.java)
    }
}
