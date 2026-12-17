package me.rerere.rikkalaw.ui.pages.setting

import me.rerere.rikkalaw.Screen
import me.rerere.rikkalaw.data.vector.EmbeddingModelFiles
import me.rerere.rikkalaw.data.vector.EmbeddingReadiness
import me.rerere.rikkalaw.legal.rag.LIBRARY_PROJECT_ID
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Image02
import me.rerere.hugeicons.stroke.Clean
import me.rerere.hugeicons.stroke.Delete01
import me.rerere.hugeicons.stroke.Upload02
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Switch
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import me.rerere.rikkalaw.AppScope
import me.rerere.rikkalaw.data.datastore.SettingsStore
import me.rerere.rikkalaw.data.files.saveUploadFromUri
import me.rerere.rikkalaw.legal.rag.LegalIngestor
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch
import me.rerere.rikkalaw.data.db.entity.ManagedFileEntity
import me.rerere.rikkalaw.R
import me.rerere.rikkalaw.data.files.FileFolders
import me.rerere.rikkalaw.data.files.FilesManager
import me.rerere.rikkalaw.ui.components.nav.BackButton
import me.rerere.rikkalaw.ui.context.LocalToaster
import me.rerere.rikkalaw.ui.theme.CustomColors
import me.rerere.rikkalaw.utils.fileSizeToString
import org.koin.compose.koinInject
import java.io.File
import me.rerere.rikkalaw.ui.components.ui.RikkaLawSheet
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingFilesPage(
    filesManager: FilesManager = koinInject(),
    settingsStore: SettingsStore = koinInject(),
    ingestor: LegalIngestor = koinInject(),
    legalIndex: me.rerere.rikkalaw.legal.rag.LegalIndex = koinInject(),
    appScope: AppScope = koinInject(),
) {
    val settings by settingsStore.settingsFlow.collectAsStateWithLifecycle()
    var uploading by remember { mutableStateOf(false) }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val gridState = rememberLazyStaggeredGridState()
    val scope = rememberCoroutineScope()
    val toaster = LocalToaster.current
    val folders = remember { listOf(FileFolders.UPLOAD) }

    // Resolve string resources up front
    val deletedToast = stringResource(R.string.setting_files_page_deleted_toast)
    val deleteFailedToast = stringResource(R.string.setting_files_page_delete_failed_toast)
    val cleanedToast = stringResource(R.string.setting_files_page_cleaned_toast)
    val cleanFailedToast = stringResource(R.string.setting_files_page_clean_failed_toast)

    var selectedFolder by remember { mutableStateOf(FileFolders.UPLOAD) }
    var pendingDelete by remember { mutableStateOf<ManagedFileEntity?>(null) }
    var showCleanSheet by remember { mutableStateOf(false) }
    var selectedCleanRange by remember { mutableStateOf(CleanRange.DAYS_7) }
    val files by filesManager.observe(selectedFolder).collectAsStateWithLifecycle(initialValue = emptyList())
    val navController = me.rerere.rikkalaw.ui.context.LocalNavController.current
    var indexRefresh by remember { mutableStateOf(0) }
    val library = rememberLibraryIndex(legalIndex, ingestor, indexRefresh)
    val context = LocalContext.current
    val embeddingConfigured = EmbeddingReadiness.isReady(settings, EmbeddingModelFiles.installedFiles(context))

    // Index files that are in the upload folder but not (yet) in the Library project — files
    // uploaded before the switch was on, uploaded via chat, or whose indexing failed.
    fun indexFiles(targets: List<ManagedFileEntity>) {
        if (targets.isEmpty()) return
        appScope.launch {
            var ok = 0; val errors = ArrayList<String>()
            for (f in targets) {
                runCatching {
                    withContext(Dispatchers.IO) {
                        ingestor.ingestFile(ingestor.libraryProject().id, filesManager.getFile(f), f.displayName)
                    }
                }.onSuccess { ok++ }.onFailure { errors += "${f.displayName}: ${it.message}" }
            }
            indexRefresh++
            toaster.show(buildString {
                append("Indexed $ok of ${targets.size} file(s) for AI search")
                if (!embeddingConfigured) append(" (keyword only — no embedding model set)")
                if (errors.isNotEmpty()) append(". ").append(errors.joinToString("; ").take(200))
            })
        }
    }

    // Direct upload. Files land in the managed upload folder (usable as chat attachments and by
    // the file tools) and, when enabled, are also indexed into the Library project for RAG.
    val uploadLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        uploading = true
        val index = settings.indexUploads
        appScope.launch {
            var saved = 0; var indexed = 0; val errors = ArrayList<String>()
            for (u in uris) {
                val entity = runCatching { filesManager.saveUploadFromUri(u) }
                    .onFailure { errors += (it.message ?: it.toString()) }.getOrNull() ?: continue
                saved++
                if (index) {
                    runCatching {
                        withContext(Dispatchers.IO) {
                            ingestor.ingestFile(ingestor.libraryProject().id, filesManager.getFile(entity), entity.displayName)
                        }
                    }.onSuccess { indexed++ }.onFailure { errors += "${entity.displayName}: ${it.message}" }
                    indexRefresh++
                }
            }
            uploading = false
            toaster.show(buildString {
                append("Uploaded $saved file(s)")
                if (index) {
                    append(", $indexed indexed for AI search")
                    append(if (embeddingConfigured) "; embedding started" else " (keyword only — no embedding model set)")
                } else append("; AI indexing is off")
                if (errors.isNotEmpty()) append(". ").append(errors.joinToString("; ").take(200))
            })
        }
    }

    if (pendingDelete != null) {
        val target = pendingDelete!!
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(stringResource(R.string.setting_files_page_delete_file_title)) },
            text = { Text(target.displayName) },
            confirmButton = {
                TextButton(
                    onClick = {
                        scope.launch {
                            val ok = filesManager.delete(target.id, deleteFromDisk = true)
                            if (ok) {
                                toaster.show(deletedToast)
                            } else {
                                toaster.show(deleteFailedToast)
                            }
                            pendingDelete = null
                        }
                    }
                ) {
                    Text(stringResource(R.string.setting_files_page_delete_action))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text(stringResource(R.string.setting_files_page_cancel_action))
                }
            }
        )
    }

    if (showCleanSheet) {
        val sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        )
        RikkaLawSheet(
            onDismissRequest = { showCleanSheet = false },
            sheetState = sheetState,
        ) {
            CleanFilesSheet(
                selectedRange = selectedCleanRange,
                onRangeSelected = { selectedCleanRange = it },
                onClean = {
                    showCleanSheet = false
                    scope.launch {
                        val ok = selectedCleanRange.days?.let { days ->
                            filesManager.deleteOlderThan(
                                folder = selectedFolder,
                                cutoffMillis = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(days.toLong()),
                            )
                        } ?: filesManager.deleteAll(selectedFolder)
                        toaster.show(if (ok) cleanedToast else cleanFailedToast)
                    }
                },
            )
        }
    }

    Scaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.setting_files_page_title)) },
                navigationIcon = { BackButton() },
                actions = {
                    IconButton(
                        onClick = { showCleanSheet = true },
                        enabled = files.isNotEmpty(),
                    ) {
                        Icon(
                            imageVector = HugeIcons.Clean,
                            contentDescription = stringResource(R.string.setting_files_page_clean_content_description),
                        )
                    }
                },
                scrollBehavior = scrollBehavior,
                colors = CustomColors.topBarColors
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { if (!uploading) uploadLauncher.launch(arrayOf("*/*")) },
                icon = { Icon(HugeIcons.Upload02, contentDescription = null) },
                text = { Text(if (uploading) "Uploading…" else "Upload") },
            )
        },
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = CustomColors.topBarColors.containerColor
    ) { innerPadding ->
        val layoutDirection = LocalLayoutDirection.current
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    top = innerPadding.calculateTopPadding(),
                    start = innerPadding.calculateStartPadding(layoutDirection),
                    end = innerPadding.calculateEndPadding(layoutDirection),
                )
        ) {
            FolderRow(
                folders = folders,
                selectedFolder = selectedFolder,
                onFolderSelected = { selectedFolder = it }
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Index uploads for AI search", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Adds each upload to the Library project (full-text, exact-phrase and citation index; " +
                            "embedded automatically when an embedding model is set).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(12.dp))
                Switch(
                    checked = settings.indexUploads,
                    onCheckedChange = { v -> scope.launch { settingsStore.update { it.copy(indexUploads = v) } } },
                )
            }

            if (selectedFolder == FileFolders.UPLOAD) {
                val unindexed = files.filter { library.docFor(it.displayName) == null && library.progressFor(null, it.displayName) == null }
                LibraryIndexPanel(
                    snapshot = library,
                    settings = settings,
                    indexUploads = settings.indexUploads,
                    unindexedCount = unindexed.size,
                    onRetryEmbedding = {
                        ingestor.scheduleProjectEmbedding(LIBRARY_PROJECT_ID)
                        indexRefresh++
                        toaster.show("Embedding started")
                    },
                    onIndexMissing = { indexFiles(unindexed) },
                    onOpenModels = { navController.navigate(Screen.SettingEmbedding) },
                    onOpenProjects = { navController.navigate(Screen.Projects) },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }

            if (files.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(stringResource(R.string.setting_files_page_no_files))
                }
            } else {
                LazyVerticalStaggeredGrid(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        top = 16.dp,
                        end = 16.dp,
                        bottom = innerPadding.calculateBottomPadding() + 16.dp,
                    ),
                    verticalItemSpacing = 8.dp,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    state = gridState,
                    columns = StaggeredGridCells.Fixed(2)
                ) {
                    items(files, key = { it.id }) { file ->
                        val indexStatus = if (selectedFolder == FileFolders.UPLOAD) {
                            val doc = library.docFor(file.displayName)
                            fileIndexStatus(doc, library.progressFor(doc, file.displayName), embeddingConfigured)
                        } else null
                        FileItem(
                            file = file,
                            fileOnDisk = filesManager.getFile(file),
                            onDelete = { pendingDelete = file },
                            indexStatus = indexStatus,
                            onIndex = { indexFiles(listOf(file)) },
                        )
                    }
                }
            }
        }
    }
}

private enum class CleanRange(val days: Int?) {
    DAYS_7(7),
    DAYS_14(14),
    DAYS_30(30),
    ALL(null),
}

@Composable
private fun CleanFilesSheet(
    selectedRange: CleanRange,
    onRangeSelected: (CleanRange) -> Unit,
    onClean: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp)
            .padding(bottom = 16.dp),
    ) {
        Text(
            text = stringResource(R.string.setting_files_page_clean_title),
            style = MaterialTheme.typography.headlineSmall,
        )
        Text(
            text = stringResource(R.string.setting_files_page_clean_range_description),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp, bottom = 12.dp),
        )

        CleanRange.entries.forEach { range ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onRangeSelected(range) }
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(
                    selected = selectedRange == range,
                    onClick = { onRangeSelected(range) },
                )
                Text(
                    text = range.days?.let {
                        stringResource(R.string.setting_files_page_clean_older_than_days, it)
                    } ?: stringResource(R.string.setting_files_page_clean_all),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
        }

        TextButton(
            onClick = onClean,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
        ) {
            Text(stringResource(R.string.setting_files_page_clean_action))
        }
    }
}

@Composable
private fun FolderRow(
    folders: List<String>,
    selectedFolder: String,
    onFolderSelected: (String) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        folders.forEach { folder ->
            FilterChip(
                selected = selectedFolder == folder,
                onClick = { onFolderSelected(folder) },
                label = { Text(folderDisplayName(folder)) }
            )
        }
    }
}

@Composable
private fun folderDisplayName(folder: String): String = when (folder) {
    FileFolders.UPLOAD -> stringResource(R.string.setting_files_page_folder_upload)
    else -> folder
}

@Composable
private fun FileItem(
    file: ManagedFileEntity,
    fileOnDisk: File,
    onDelete: () -> Unit,
    indexStatus: Pair<String, Boolean>? = null,
    onIndex: () -> Unit = {},
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = CustomColors.listItemColors.containerColor)
    ) {
        Column {
            Box(
                modifier = Modifier.fillMaxWidth()
            ) {
                if (file.mimeType.startsWith("image/")) {
                    AsyncImage(
                        model = fileOnDisk,
                        contentDescription = file.displayName,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(4f / 3f),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(4f / 3f),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = HugeIcons.Image02,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.align(Alignment.TopEnd)
                ) {
                    Icon(
                        HugeIcons.Delete01,
                        contentDescription = stringResource(R.string.setting_files_page_delete_content_description)
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp)
            ) {
                Text(
                    text = file.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = file.mimeType,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = file.sizeBytes.fileSizeToString(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (indexStatus != null) {
                    val (label, isProblem) = indexStatus
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isProblem) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    if (label.startsWith("Not indexed") || label.startsWith("Failed")) {
                        androidx.compose.material3.TextButton(onClick = onIndex) { Text("Index for AI search") }
                    }
                }
            }
        }
    }
}
