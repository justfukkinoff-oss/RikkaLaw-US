package me.rerere.rikkalaw.di

import android.content.Context
import me.rerere.rikkalaw.data.files.FileFolders
import me.rerere.rikkalaw.data.files.FilesManager
import me.rerere.rikkalaw.data.files.SkillManager
import me.rerere.rikkalaw.data.repository.ConversationRepository
import me.rerere.rikkalaw.data.repository.FavoriteRepository
import me.rerere.rikkalaw.data.repository.FolderRepository
import me.rerere.rikkalaw.data.repository.FilesRepository
import me.rerere.rikkalaw.data.repository.GenMediaRepository
import me.rerere.rikkalaw.data.repository.MemoryRepository
import me.rerere.rikkalaw.data.repository.WorkspaceRepository
import me.rerere.workspace.ProotShellRunner
import me.rerere.workspace.RootfsInstaller
import me.rerere.workspace.WorkspaceBindMount
import me.rerere.workspace.WorkspaceManager
import org.koin.dsl.module
import java.io.File

val repositoryModule = module {
    single {
        ConversationRepository(get(), get(), get(), get(), get(), get(), get())
    }

    single {
        FolderRepository(get(), get())
    }

    single {
        MemoryRepository(get())
    }

    /**
     * The memory write gate: pure rules from :runtime + Room + the embedding model. Provided
     * next to the repository because it is the repository's write door, not a feature of a
     * particular surface.
     */
    single {
        me.rerere.rikkalaw.data.repository.MemoryFactRepository(
            database = get(),
            dao = get(),
        )
    }

    /**
     * Fact extraction: prompt + parse + commit. The model call itself is injected by
     * ChatService, which already owns provider resolution and usage accounting.
     */
    single {
        me.rerere.rikkalaw.data.ai.FactExtractor(repository = get())
    }

    /**
     * Cross-store read path for `memory_lookup`: hot memories (with their stored vectors when
     * the same model is installed) plus extracted facts, ranked together.
     */
    single {
        me.rerere.rikkalaw.data.repository.MemoryLookupService(
            memoryRepository = get(),
            factRepository = get(),
            embeddings = get(),
        )
    }

    single {
        me.rerere.rikkalaw.data.repository.MemoryWriteGate(
            repository = get(),
            memoryDAO = get(),
            embeddings = get(),
        )
    }

    single {
        GenMediaRepository(get())
    }

    single {
        FilesRepository(get())
    }

    single {
        FavoriteRepository(get())
    }

    single {
        val context: Context = get()
        WorkspaceManager(
            baseDir = File(context.filesDir, "workspaces"),
            shellRunner = ProotShellRunner(
                nativeLibraryDir = File(context.applicationInfo.nativeLibraryDir),
            ),
            // The same mount table is used for both the -b parameter of PRoot and the path resolution of the file tool to avoid drift between the two places.
            bindMounts = listOf(
                WorkspaceBindMount(
                    source = File(context.filesDir, FileFolders.SKILLS).apply { mkdirs() },
                    target = "/skills",
                ),
                WorkspaceBindMount(
                    source = File(context.filesDir, FileFolders.TOOL_OUTPUTS).apply { mkdirs() },
                    target = "/tool_outputs",
                ),
                WorkspaceBindMount(
                    source = File(context.filesDir, FileFolders.UPLOAD).apply { mkdirs() },
                    target = "/upload",
                ),
            ),
        )
    }

    single {
        RootfsInstaller(get())
    }

    single {
        WorkspaceRepository(get(), get(), get(), get())
    }

    single {
        FilesManager(get(), get(), get())
    }

    single {
        SkillManager(get(), get())
    }
}
