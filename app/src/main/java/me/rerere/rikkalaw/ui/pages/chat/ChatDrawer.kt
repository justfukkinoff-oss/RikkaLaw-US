package me.rerere.rikkalaw.ui.pages.chat

import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.font.FontWeight
import me.rerere.hugeicons.stroke.Rocket01
import me.rerere.rikkalaw.ui.components.ui.RikkaLawSheet
import me.rerere.rikkalaw.ui.components.ui.RikkaLawSheetItemSpacing
import me.rerere.rikkalaw.ui.components.ui.RikkaLawSheetPadding
import me.rerere.rikkalaw.ui.components.ui.RikkaLawSheetRow
import me.rerere.rikkalaw.ui.components.ui.SEAM_SHADOW_WIDTH
import me.rerere.rikkalaw.ui.components.ui.conversationDrawerSurface
import me.rerere.rikkalaw.ui.components.ui.drawerSeamShadowAlpha
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.collectAsLazyPagingItems
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ChartColumn
import me.rerere.hugeicons.stroke.Delete01
import me.rerere.hugeicons.stroke.Folder01
import me.rerere.hugeicons.stroke.FolderAdd
import me.rerere.hugeicons.stroke.Image02
import me.rerere.hugeicons.stroke.InLove
import me.rerere.hugeicons.stroke.LanguageCircle
import me.rerere.hugeicons.stroke.LookTop
import me.rerere.hugeicons.stroke.PencilEdit01
import me.rerere.hugeicons.stroke.Search01
import me.rerere.hugeicons.stroke.Video01
import me.rerere.hugeicons.stroke.Settings03
import me.rerere.hugeicons.stroke.Sparkles
import me.rerere.hugeicons.stroke.TransactionHistory
import me.rerere.rikkalaw.R
import me.rerere.rikkalaw.ui.components.ui.AppDropdownMenu
import me.rerere.rikkalaw.ui.components.ui.AppMenuEntry
import me.rerere.rikkalaw.Screen
import me.rerere.rikkalaw.data.datastore.Settings
import me.rerere.rikkalaw.data.datastore.getCurrentAssistant
import me.rerere.rikkalaw.ui.theme.LocalDarkMode
import me.rerere.rikkalaw.data.model.Assistant
import me.rerere.rikkalaw.data.model.Conversation
import me.rerere.rikkalaw.data.model.Folder
import me.rerere.rikkalaw.data.repository.ConversationRepository
import me.rerere.rikkalaw.ui.components.ai.AssistantPicker
import me.rerere.rikkalaw.ui.components.ui.BackupReminderCard
import me.rerere.rikkalaw.ui.components.ui.AssistantAvatar
import me.rerere.rikkalaw.ui.components.ui.UIAvatar
import me.rerere.rikkalaw.ui.components.ui.frostedPlate
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import me.rerere.rikkalaw.ui.context.LocalToaster
import me.rerere.rikkalaw.ui.context.Navigator
import com.dokar.sonner.ToastType
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.blur.material3.Material3
import me.rerere.rikkalaw.ui.hooks.EditStateContent
import me.rerere.rikkalaw.ui.hooks.readBooleanPreference
import me.rerere.rikkalaw.ui.hooks.rememberIsPlayStoreVersion
import me.rerere.rikkalaw.ui.hooks.useEditState
import me.rerere.rikkalaw.utils.navigateToChatPage
import me.rerere.rikkalaw.utils.toDp
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import kotlin.uuid.Uuid

@Composable
fun ChatDrawerContent(
    navController: Navigator,
    vm: ChatVM,
    settings: Settings,
    current: Conversation,
    hazeState: HazeState,
    // The sheet's width *and* the distance the page is pushed: the caller derives both from
    // `conversationDrawerWidthFor`, so the sheet and the page card never disagree at the seam.
    drawerWidth: Dp = 320.dp,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val toaster = LocalToaster.current
    val isPlayStore = rememberIsPlayStoreVersion()
    val repo = koinInject<ConversationRepository>()

    val activity = context as ComponentActivity
    val drawerVm: ChatDrawerVM = koinViewModel(viewModelStoreOwner = activity)

    val conversations = drawerVm.conversations.collectAsLazyPagingItems()
    // Batch 4 - The corner mark on the "Task" entrance: the number of unfinished tasks (including BLOCKED / REVIEW waiting for you to process).
    val missionBadge by drawerVm.missionBadge.collectAsStateWithLifecycle()
    val folders by drawerVm.folders.collectAsStateWithLifecycle()
    val selectedFolderId by drawerVm.selectedFolderId.collectAsStateWithLifecycle()
    val archiveFolderId by drawerVm.archiveFolderId.collectAsStateWithLifecycle()
    val protectedFolderId by drawerVm.protectedFolderId.collectAsStateWithLifecycle()
    val conversationListState = rememberLazyListState(
        initialFirstVisibleItemIndex = drawerVm.scrollIndex,
        initialFirstVisibleItemScrollOffset = drawerVm.scrollOffset,
    )

    LaunchedEffect(conversationListState) {
        snapshotFlow {
            conversationListState.firstVisibleItemIndex to
                conversationListState.firstVisibleItemScrollOffset
        }
            .distinctUntilChanged()
            .collectLatest { (index, offset) ->
                drawerVm.saveScrollPosition(index, offset)
            }
    }

    val conversationJobs by vm.conversationJobs.collectAsStateWithLifecycle(
        initialValue = emptyMap(),
    )

    // Nickname editing status
    val nicknameEditState = useEditState<String> { newNickname ->
        vm.updateSettings(
            settings.copy(
                displaySetting = settings.displaySetting.copy(
                    userNickname = newNickname
                )
            )
        )
    }

    // Mobile conversation status
    var showMoveToAssistantSheet by remember { mutableStateOf(false) }
    var conversationToMove by remember { mutableStateOf<Conversation?>(null) }
    val bottomSheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden)

    // Folder related status
    var showMoveToFolderSheet by remember { mutableStateOf(false) }
    var conversationToMoveFolder by remember { mutableStateOf<Conversation?>(null) }
    val folderSheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden)
    var showCreateFolderDialog by remember { mutableStateOf(false) }
    // Multi-select: Long press the menu to enter; batch move to existing folders in the bottom bar, or create a new folder and move it directly.
    var selectionMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf(emptySet<Uuid>()) }
    var batchMove by remember { mutableStateOf(false) }
    var showDeleteSelectedDialog by remember { mutableStateOf(false) }
    fun exitSelection() {
        selectionMode = false
        selectedIds = emptySet()
        batchMove = false
        showDeleteSelectedDialog = false
        drawerVm.setMultiSelectActive(false)
    }
    fun enterSelection(conversation: Conversation) {
        selectionMode = true
        selectedIds = setOf(conversation.id)
        drawerVm.setMultiSelectActive(true)
    }
    fun toggleSelected(conversation: Conversation) {
        selectedIds = if (conversation.id in selectedIds) {
            selectedIds - conversation.id
        } else {
            selectedIds + conversation.id
        }
    }
    // The large-screen permanent drawer does not have the outer "Close Drawer" return button, so you can directly exit the multi-select here.
    // The return key of ChatPage on the mobile phone is registered later and drawerVm.requestExitMultiSelect() will be used instead.
    BackHandler(enabled = selectionMode) { exitSelection() }
    val exitMultiSelectTick by drawerVm.exitMultiSelectTick.collectAsStateWithLifecycle()
    LaunchedEffect(exitMultiSelectTick) {
        if (exitMultiSelectTick != 0) exitSelection()
    }
    DisposableEffect(Unit) {
        onDispose { drawerVm.setMultiSelectActive(false) }
    }
    LaunchedEffect(selectedFolderId, settings.assistantId) {
        if (selectionMode) exitSelection()
    }
    var folderToRename by remember { mutableStateOf<Folder?>(null) }
    var folderToDelete by remember { mutableStateOf<Folder?>(null) }
    // Share with top title click, see ChatDrawerVM.conversationToRename
    val conversationToRename by drawerVm.conversationToRename.collectAsStateWithLifecycle()

    // Menu popup status
    var showMenuPopup by remember { mutableStateOf(false) }

    var bottomBarHeightPx by remember { mutableStateOf(0) }
    val bottomBarHeight = with(LocalDensity.current) { bottomBarHeightPx.toDp() }
    // The upper functional area is fixedly suspended at the top, and the dialogue list scrolls below it; the measured height is used to leave top space for the list.
    var topAreaHeightPx by remember { mutableStateOf(0) }
    val topAreaHeight = with(LocalDensity.current) { topAreaHeightPx.toDp() }

    // The visual language of the drawer (RikkaLaw v0.8.4): right-angled base + shadow cast by the page + gradient tulle;
    // The upper and lower ribbons are switched between capsule/card paths by DisplaySetting.drawerCapsules.
    val scheme = MaterialTheme.colorScheme
    val darkTheme = LocalDarkMode.current
    val drawerSurface = conversationDrawerSurface(darkTheme)
    val drawerShape: Shape = RectangleShape
    val drawerBlurStyle = HazeBlurStyle.Material3 {
        blurRadius(26.dp)
    }
    // When the photo wallpaper is displayed on the chat page (API 31+), the cards in the drawer are changed to frosted: the page behind the blur is layered with a layer of translucent color.
    // No more opaque white patches. Leave it as is if there is no wallpaper or the system does not support blur.
    val drawerAssistant = settings.getCurrentAssistant()
    // The overlay color is lighter than Global Frost (see DrawerFrost.kt), and the card blends into the panel, distinguished by thin strokes.
    val drawerFrost = drawerFrostedPlateSpec(
        photoShown = chatPhotoShown(
            effectiveBackground(
                darkTheme = LocalDarkMode.current,
                background = drawerAssistant.background,
                darkBackground = drawerAssistant.darkBackground,
                lightBackground = drawerAssistant.lightBackground,
                mode = drawerAssistant.backgroundMode,
            ),
            drawerAssistant.useGradientBackground,
        ),
        sdkInt = Build.VERSION.SDK_INT,
        darkTheme = LocalDarkMode.current,
    )
    val drawerFrostBorder = if (drawerFrost != null) {
        BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = DRAWER_FROST_OUTLINE_ALPHA))
    } else {
        null
    }
    // There are two options for the drawer's ribbon, which are switched by DisplaySetting.drawerCapsules (on by default):
      //- On: No base plate. The identity line, the two entrances, the folders, the bottom movements are each small capsules that fall directly on the frosted drawers;
        //The list fades out (drawerFadeEdges) in the section where the control is located, so there is no need for a card to cover the scrolled text.
      //- Off: Return to the original upper and lower floating island cards (shaded or frosted), the behavior is exactly the same as before.
    val drawerCapsules = settings.displaySetting.drawerCapsules
    val topBarShape = RoundedCornerShape(20.dp)

    // The top two reminder cards are retained in both approaches: they are content, not the control panel.
    val drawerBanners: @Composable () -> Unit = {
        BackupReminderCard(
            settings = settings,
            onClick = { navController.navigate(Screen.Backup) },
            modifier = if (drawerFrost != null) {
                Modifier.frostedPlate(hazeState, MaterialTheme.shapes.medium, drawerFrost)
            } else {
                Modifier
            },
            colors = if (drawerFrost != null) {
                CardDefaults.cardColors(containerColor = Color.Transparent)
            } else {
                CardDefaults.cardColors()
            },
        )
    }

    // The identity area (avatar at the top, nickname at the bottom) is located alongside the two common entrances. The two paths share this area, the only difference is that
    // Whether the outside is wrapped with a card, and whether the entrance is a round or a capsule.
    val drawerChrome: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        horizontal = if (drawerCapsules) 0.dp else 16.dp,
                        vertical = if (drawerCapsules) 0.dp else 8.dp,
                    ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (drawerCapsules) 8.dp else 12.dp),
            ) {
                // The nickname itself is the editing entrance (the original pencil icon has been removed, click on the name to change it),
                // Therefore, there is no longer an additional click hotspot here, and only the accessibility label is attached to the nickname.
                Column(
                    modifier = Modifier.widthIn(max = if (drawerCapsules) 84.dp else 96.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    UIAvatar(
                        name = settings.displaySetting.userNickname.ifBlank { stringResource(R.string.user_default_name) },
                        value = settings.displaySetting.userAvatar,
                        onUpdate = { newAvatar ->
                            vm.updateSettings(
                                settings.copy(
                                    displaySetting = settings.displaySetting.copy(
                                        userAvatar = newAvatar
                                    )
                                )
                            )
                        },
                        modifier = Modifier.size(if (drawerCapsules) 44.dp else 50.dp),
                    )

                    Text(
                        text = settings.displaySetting.userNickname.ifBlank { stringResource(R.string.user_default_name) },
                        style = if (drawerCapsules) {
                            MaterialTheme.typography.labelLarge
                        } else {
                            MaterialTheme.typography.titleSmall
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .clip(MaterialTheme.shapes.small)
                            .clickable(
                                onClickLabel = stringResource(R.string.accessibility_edit_nickname),
                            ) {
                                nicknameEditState.open(settings.displaySetting.userNickname)
                            }
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }

                DrawerActions(
                    navController = navController,
                    capsule = drawerCapsules,
                    modifier = Modifier.weight(1f),
                )
            }

            FolderBar(
                protectedFolderId = protectedFolderId,
                folders = folders,
                selectedFolderId = selectedFolderId,
                onSelect = { drawerVm.selectFolder(it) },
                onCreate = {
                    // "New" on the folder bar is a normal folder creation, and the batch move mark in the multi-select cannot be used.
                    batchMove = false
                    showCreateFolderDialog = true
                },
                onRename = { folderToRename = it },
                onDelete = { folderToDelete = it },
                modifier = Modifier.padding(horizontal = if (drawerCapsules) 0.dp else 12.dp),
            )
        }
    }

    // Upper Ribbon: Fixed and suspended at the top of the drawer; the conversation list scrolls beneath it.
    val drawerTopArea: @Composable () -> Unit = {
        if (drawerCapsules) {
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                DrawerSearchField(
                    onClick = { navController.navigate(Screen.MessageSearch) },
                )
                drawerBanners()
                drawerChrome()
            }
        } else {
            Column(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DrawerSearchField(
                    onClick = { navController.navigate(Screen.MessageSearch) },
                )
                drawerBanners()

                // Upper Ribbon: An M3 padded card (shaded as floating). Deliberately not using hazeGlass here - two fixed
                // There is no refracted content under the cards (the dialogue list leaves upper and lower padding for them), and the empty back panel will make the glass handle
                // The edge of the card is rendered into a circle of gray, and there is an obvious color difference between the center and the edge of the card, so it is directly replaced with a solid color card.
                // Over a photo (API 31+) the card is frosted instead. No shadow then: it would show
                // through the translucent tint as a grey rim.
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (drawerFrost != null) {
                                Modifier.frostedPlate(
                                    hazeState, topBarShape, drawerFrost,
                                    tint = MaterialTheme.colorScheme.surface,
                                )
                            } else {
                                Modifier.shadow(4.dp, topBarShape, clip = false)
                            }
                        ),
                    shape = topBarShape,
                    color = if (drawerFrost != null) Color.Transparent else MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = drawerFrostBorder,
                    tonalElevation = 0.dp,
                ) {
                    Column(
                        modifier = Modifier.padding(vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        drawerChrome()
                    }
                }
            }
        }
    }

    ModalDrawerSheet(
        modifier = Modifier
            .width(drawerWidth)
            .clip(drawerShape)
            .hazeBlur(
                input = HazeInput.Sources(hazeState),
                style = drawerBlurStyle,
            )
            // The tulle is drawn on the modifier of the sheet, not in the content: the content of ModalDrawerSheet will be drawn by the system bar
            // If the padding is pushed away and drawn within the content, there will be no tulle on the status bar, and a horizontal band of different colors will be exposed.
            // The color is taken from the drawerSurface itself, which is the same value as the seamColor of PushDrawerContent; that layer is dark
            // It is already included in drawerSurface and will not be repeated here.
            .background(
                Brush.verticalGradient(
                    listOf(
                        drawerSurface.copy(alpha = if (darkTheme) 0.93f else 0.90f),
                        drawerSurface.copy(alpha = if (darkTheme) 0.98f else 0.96f),
                    )
                )
            ),
        drawerShape = drawerShape,
        drawerContainerColor = Color.Transparent,
        drawerContentColor = scheme.onSurface,
        drawerTonalElevation = 0.dp,
    ) {
        // The list covers the entire block and rolls under the upper and lower glass cards; the upper functional area is fixed and suspended, and the bottom functional area floats above the list.
        Box(modifier = Modifier.fillMaxSize()) {
            ConversationList(
                current = current,
                conversations = conversations,
                conversationJobs = conversationJobs.keys,
                listState = conversationListState,
                contentPadding = PaddingValues(top = topAreaHeight + 12.dp, bottom = bottomBarHeight + 12.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .then(
                        // The capsule path does not have a bottom plate in front of the list, so the list itself fades out at the section where the control is located;
                        // The card path is obscured by the card, maintaining the original hard border.
                        if (drawerCapsules) {
                            Modifier.drawerFadeEdges(
                                topFade = topAreaHeight,
                                bottomFade = bottomBarHeight,
                            )
                        } else {
                            Modifier
                        }
                    ),
                onClick = {
                    navigateToChatPage(navController, it.id)
                },
                onRename = {
                    drawerVm.requestRenameConversation(it)
                },
                onDelete = {
                    scope.launch {
                        vm.deleteConversation(it).join()
                        conversations.refresh()
                        if (it.id == current.id) {
                            navigateToChatPage(navController)
                        }
                    }
                },
                onPin = {
                    vm.updatePinnedStatus(it)
                },
                onMoveToAssistant = {
                    conversationToMove = it
                    batchMove = false
                    showMoveToAssistantSheet = true
                },
                onMoveToFolder = {
                    conversationToMoveFolder = it
                    batchMove = false
                    showMoveToFolderSheet = true
                },
                selectionMode = selectionMode,
                selectedIds = selectedIds,
                onToggleSelect = { toggleSelected(it) },
                onEnterSelection = { enterSelection(it) },
            )

            // The shadow cast by the page on the drawer: a narrow strip against the right edge, deepening to the right.
            // It's drawn after the list and before the top and bottom cards, so the two floating cards cover it - the shadow only falls on
            // There will be no gray edge along the edges of the cards on the bottom of the drawer.
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxHeight()
                    .width(SEAM_SHADOW_WIDTH)
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                Color.Transparent,
                                // It has the same origin and intensity as the one added by PushDrawerContent at the rounded corner of the page.
                                scheme.scrim.copy(alpha = drawerSeamShadowAlpha(darkTheme)),
                            )
                        )
                    )
            )

            // The upper ribbon: fixed and suspended on the top of the drawer, and the dialogue list is refracted and blurred by the glass when rolling under it.
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .onSizeChanged { topAreaHeightPx = it.height },
            ) {
                drawerTopArea()
            }

            // Bottom functional area: The two methods are the same as the top - when it is opened, it is the assistant capsule + five action capsules, and when it is closed, it returns to
            // Original M3 filler card floating island. The margins are symmetrical to the top and avoid the system gesture navigation bar.
            val bottomBarShape = RoundedCornerShape(20.dp)
            // Multi-selection bar/helper row + five actions: both paths share the same content, just different shells.
            val drawerBottomContent: @Composable () -> Unit = {
                if (selectionMode) {
                    SelectionActionBar(
                        capsule = drawerCapsules,
                        count = selectedIds.size,
                        onCancel = { exitSelection() },
                        onDelete = {
                            if (selectedIds.isNotEmpty()) showDeleteSelectedDialog = true
                        },
                        onMove = {
                            if (selectedIds.isNotEmpty()) {
                                batchMove = true
                                conversationToMoveFolder = null
                                showMoveToFolderSheet = true
                            }
                        },
                        onCreateAndMove = {
                            if (selectedIds.isNotEmpty()) {
                                batchMove = true
                                showCreateFolderDialog = true
                            }
                        },
                        onMoveToAssistant = {
                            if (selectedIds.isNotEmpty()) {
                                batchMove = true
                                conversationToMove = null
                                showMoveToAssistantSheet = true
                            }
                        },
                    )
                } else {
                    // Helper selector
                    AssistantPicker(
                        settings = settings,
                        onUpdateSettings = {
                            val updateJob = vm.updateSettings(it)
                            scope.launch {
                                updateJob.join()
                                val id = if (context.readBooleanPreference("create_new_conversation_on_start", true)) {
                                    Uuid.random()
                                } else {
                                    repo.getConversationsOfAssistant(it.assistantId)
                                        .first()
                                        .firstOrNull()
                                        ?.id ?: Uuid.random()
                                }
                                navigateToChatPage(navigator = navController, chatId = id)
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                // Capsule path: The assistant row itself is a capsule, falling directly on the frosted panel; the card path consists of the outside
                                // The card provides a base, no background color is added here.
                                if (drawerCapsules) {
                                    Modifier
                                        .clip(DrawerCapsuleShape)
                                        .background(drawerCapsuleColor())
                                } else {
                                    Modifier
                                }
                            ),
                        onClickSetting = {
                            val currentAssistantId = settings.assistantId
                            navController.navigate(Screen.AssistantDetail(id = currentAssistantId.toString()))
                        }
                    )

                    Row(
                        horizontalArrangement = if (drawerCapsules) {
                            Arrangement.spacedBy(6.dp)
                        } else {
                            Arrangement.SpaceAround
                        },
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = if (drawerCapsules) 0.dp else 4.dp)
                    ) {
                        DrawerAction(
                            modifier = Modifier.weight(1f),
                            capsule = drawerCapsules,
                            icon = { Icon(HugeIcons.LookTop, null) },
                            label = stringResource(R.string.chat_drawer_nav_assistant),
                            contentDescription = stringResource(R.string.assistant_page_title),
                            onClick = { navController.navigate(Screen.Assistant) },
                        )
                        Box(modifier = Modifier.weight(1f)) {
                            DrawerAction(
                                modifier = Modifier.fillMaxWidth(),
                                capsule = drawerCapsules,
                                icon = { Icon(HugeIcons.Sparkles, null) },
                                label = stringResource(R.string.chat_drawer_nav_more),
                                contentDescription = stringResource(R.string.menu),
                                onClick = { showMenuPopup = true },
                            )
                            AppDropdownMenu(
                                expanded = showMenuPopup,
                                onDismissRequest = { showMenuPopup = false },
                                items = listOf(
                                    AppMenuEntry(
                                        text = stringResource(R.string.chat_page_menu_ai_translator),
                                        icon = HugeIcons.LanguageCircle,
                                        onClick = { navController.navigate(Screen.Translator) },
                                    ),
                                    AppMenuEntry(
                                        text = stringResource(R.string.chat_page_menu_image_generation),
                                        icon = HugeIcons.Image02,
                                        onClick = { navController.navigate(Screen.ImageGen) },
                                    ),
                                    AppMenuEntry(
                                        text = stringResource(R.string.chat_page_menu_video_generation),
                                        icon = HugeIcons.Video01,
                                        onClick = { navController.navigate(Screen.VideoGen) },
                                    ),
                                ),
                            )
                        }
                        DrawerAction(
                            modifier = Modifier.weight(1f),
                            capsule = drawerCapsules,
                            icon = { Icon(HugeIcons.Folder01, null) },
                            label = "Projects",
                            contentDescription = "Projects",
                            onClick = { navController.navigate(Screen.Projects) },
                        )
                        DrawerAction(
                            modifier = Modifier.weight(1f),
                            capsule = drawerCapsules,
                            icon = { Icon(HugeIcons.InLove, null) },
                            label = stringResource(R.string.favorite_page_title),
                            contentDescription = stringResource(R.string.favorite_page_title),
                            onClick = { navController.navigate(Screen.Favorite) },
                        )
                        DrawerAction(
                            modifier = Modifier.weight(1f),
                            capsule = drawerCapsules,
                            icon = { Icon(HugeIcons.ChartColumn, null) },
                            label = stringResource(R.string.chat_drawer_statistics),
                            contentDescription = stringResource(R.string.chat_drawer_statistics),
                            onClick = { navController.navigate(Screen.Stats) },
                        )
                        DrawerAction(
                            modifier = Modifier.weight(1f),
                            capsule = drawerCapsules,
                            icon = { Icon(HugeIcons.Rocket01, null) },
                            label = stringResource(R.string.chat_drawer_nav_missions),
                            // Subscript = number of unfinished tasks (ACTIVE + BLOCKED + REVIEW); 0 is not drawn.
                            contentDescription = if (missionBadge.open > 0) {
                                stringResource(
                                    R.string.chat_drawer_nav_missions_badge_desc,
                                    missionBadge.open,
                                    missionBadge.needsUser,
                                )
                            } else {
                                stringResource(R.string.chat_drawer_nav_missions)
                            },
                            badgeCount = missionBadge.open,
                            badgeNeedsAttention = missionBadge.needsUser > 0,
                            onClick = { navController.navigate(Screen.Workbench()) },
                        )
                        DrawerAction(
                            modifier = Modifier.weight(1f),
                            capsule = drawerCapsules,
                            icon = { Icon(HugeIcons.Settings03, null) },
                            label = stringResource(R.string.settings),
                            contentDescription = stringResource(R.string.settings),
                            onClick = { navController.navigate(Screen.Setting) },
                        )
                    }
                }
            }
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = if (drawerCapsules) 12.dp else 8.dp, vertical = 8.dp)
                    .navigationBarsPadding()
                    .onSizeChanged { bottomBarHeightPx = it.height },
            ) {
                if (drawerCapsules) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        drawerBottomContent()
                    }
                } else {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (drawerFrost != null) {
                                    Modifier.frostedPlate(
                                        hazeState, bottomBarShape, drawerFrost,
                                        tint = MaterialTheme.colorScheme.surface,
                                    )
                                } else {
                                    Modifier.shadow(4.dp, bottomBarShape, clip = false)
                                }
                            ),
                        shape = bottomBarShape,
                        color = if (drawerFrost != null) Color.Transparent else MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = drawerFrostBorder,
                        tonalElevation = 0.dp,
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            drawerBottomContent()
                        }
                    }
                }
            }
        }
    }

    // Nickname editing dialog
    nicknameEditState.EditStateContent { nickname, onUpdate ->
        AlertDialog(
            onDismissRequest = {
                nicknameEditState.dismiss()
            },
            title = {
                Text(stringResource(R.string.chat_page_edit_nickname))
            },
            text = {
                OutlinedTextField(
                    value = nickname,
                    onValueChange = onUpdate,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = { Text(stringResource(R.string.chat_page_nickname_placeholder)) }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        nicknameEditState.confirm()
                    }
                ) {
                    Text(stringResource(R.string.chat_page_save))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        nicknameEditState.dismiss()
                    }
                ) {
                    Text(stringResource(R.string.chat_page_cancel))
                }
            }
        )
    }

    // Move to folder Bottom Sheet (single or batch)
    if (showMoveToFolderSheet) {
        val doMove: (Uuid?) -> Unit = { folderId ->
            val ids = if (batchMove) selectedIds.toList() else listOfNotNull(conversationToMoveFolder?.id)
            if (ids.isNotEmpty()) {
                if (batchMove) drawerVm.moveConversationsToFolder(ids, folderId)
                else drawerVm.moveConversationToFolder(ids.first(), folderId)
                scope.launch {
                    folderSheetState.hide()
                    showMoveToFolderSheet = false
                    conversationToMoveFolder = null
                    if (batchMove) exitSelection()
                    conversations.refresh()
                }
            }
        }
        RikkaLawSheet(
            onDismissRequest = {
                showMoveToFolderSheet = false
                conversationToMoveFolder = null
                batchMove = false
            },
            sheetState = folderSheetState,
            title = stringResource(R.string.chat_page_move_to_folder),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 400.dp)
                    .padding(horizontal = RikkaLawSheetPadding),
                verticalArrangement = Arrangement.spacedBy(RikkaLawSheetItemSpacing)
            ) {
                if (batchMove) {
                    Text(
                        text = stringResource(R.string.chat_page_selected_count, selectedIds.size),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                // Move out of folder (uncategorized)
                RikkaLawSheetRow(
                    title = stringResource(R.string.chat_page_remove_from_folder),
                    selected = conversationToMoveFolder?.folderId == null,
                    onClick = { doMove(null) },
                    leading = {
                        Icon(
                            imageVector = HugeIcons.Folder01,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                )

                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(RikkaLawSheetItemSpacing),
                ) {
                    items(folders) { folder ->
                        val isCurrent = folder.id == conversationToMoveFolder?.folderId
                        RikkaLawSheetRow(
                            title = folder.name,
                            selected = isCurrent,
                            onClick = { doMove(folder.id) },
                            leading = {
                                Icon(
                                    imageVector = HugeIcons.Folder01,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            },
                        )
                    }
                }
            }
        }
    }

    // New folder dialog
    if (showCreateFolderDialog) {
        var name by remember { mutableStateOf("") }
        var archive by remember { mutableStateOf(false) }
        var submitting by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = {
                if (submitting) return@AlertDialog
                showCreateFolderDialog = false
                batchMove = false
            },
            title = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.chat_page_create_folder))
                    if (batchMove) {
                        Text(
                            text = stringResource(R.string.chat_page_selected_count, selectedIds.size),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            },
            text = {
                Column {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        placeholder = { Text(stringResource(R.string.chat_page_folder_name)) }
                    )
                    // P2-23 (D7) - mark this folder as the assistant's sub-agent archive.
                    // One folder per assistant; an empty one stays deletable.
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.chat_page_folder_purpose_sub_agent),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        Switch(checked = archive, onCheckedChange = { archive = it })
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (submitting) return@TextButton
                        if (batchMove && selectedIds.isNotEmpty()) {
                            submitting = true
                            val ids = selectedIds.toList()
                            scope.launch {
                                try {
                                    drawerVm.createFolderAndMoveConversations(name, ids, archive).join()
                                    showCreateFolderDialog = false
                                    exitSelection()
                                    conversations.refresh()
                                } finally {
                                    submitting = false
                                }
                            }
                        } else {
                            drawerVm.createFolder(name, archive)
                            showCreateFolderDialog = false
                        }
                    },
                    enabled = name.isNotBlank() && !submitting
                ) { Text(stringResource(R.string.chat_page_save)) }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        if (submitting) return@TextButton
                        showCreateFolderDialog = false
                        batchMove = false
                    },
                    enabled = !submitting,
                ) {
                    Text(stringResource(R.string.chat_page_cancel))
                }
            }
        )
    }

    // Rename folder dialog
    folderToRename?.let { folder ->
        var name by remember(folder.id) { mutableStateOf(folder.name) }
        var archive by remember(folder.id) { mutableStateOf(archiveFolderId == folder.id) }
        AlertDialog(
            onDismissRequest = { folderToRename = null },
            title = { Text(stringResource(R.string.chat_page_rename_folder)) },
            text = {
                Column {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.chat_page_folder_purpose_sub_agent),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        Switch(checked = archive, onCheckedChange = { archive = it })
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        drawerVm.renameFolder(folder.id, name, archive)
                        folderToRename = null
                    },
                    enabled = name.isNotBlank()
                ) { Text(stringResource(R.string.chat_page_save)) }
            },
            dismissButton = {
                TextButton(onClick = { folderToRename = null }) {
                    Text(stringResource(R.string.chat_page_cancel))
                }
            }
        )
    }

    // Rename session dialog (top title click shares the same target state as this drawer's Rename menu item)
    conversationToRename?.let { conversation ->
        var title by remember(conversation.id) { mutableStateOf(conversation.title) }
        AlertDialog(
            onDismissRequest = { drawerVm.dismissRenameConversation() },
            title = { Text(stringResource(R.string.chat_page_rename_chat)) },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    TextButton(
                        onClick = {
                            vm.generateTitle(conversation, true)
                            drawerVm.dismissRenameConversation()
                        }
                    ) {
                        Text(stringResource(R.string.chat_page_regenerate_title))
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        drawerVm.renameConversation(conversation.id, title)
                    },
                    enabled = title.isNotBlank()
                ) { Text(stringResource(R.string.chat_page_save)) }
            },
            dismissButton = {
                TextButton(onClick = { drawerVm.dismissRenameConversation() }) {
                    Text(stringResource(R.string.chat_page_cancel))
                }
            }
        )
    }

    // Batch deletion confirmation
    if (showDeleteSelectedDialog) {
        var submitting by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = {
                if (!submitting) showDeleteSelectedDialog = false
            },
            title = { Text(stringResource(R.string.chat_page_delete_selected_title)) },
            text = {
                Text(stringResource(R.string.chat_page_delete_selected_confirm, selectedIds.size))
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (submitting || selectedIds.isEmpty()) return@TextButton
                        submitting = true
                        val ids = selectedIds.toList()
                        val deletingCurrent = current.id in ids
                        scope.launch {
                            try {
                                drawerVm.deleteConversations(ids).join()
                                showDeleteSelectedDialog = false
                                exitSelection()
                                conversations.refresh()
                                if (deletingCurrent) navigateToChatPage(navController)
                            } finally {
                                submitting = false
                            }
                        }
                    },
                    enabled = selectedIds.isNotEmpty() && !submitting,
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                ) { Text(stringResource(R.string.chat_page_delete)) }
            },
            dismissButton = {
                TextButton(
                    onClick = { if (!submitting) showDeleteSelectedDialog = false },
                    enabled = !submitting,
                ) { Text(stringResource(R.string.chat_page_cancel)) }
            },
        )
    }

    // Delete folder confirmation
    folderToDelete?.let { folder ->
        AlertDialog(
            onDismissRequest = { folderToDelete = null },
            title = { Text(stringResource(R.string.chat_page_delete_folder)) },
            text = { Text(stringResource(R.string.chat_page_delete_folder_confirm, folder.name)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        scope.launch {
                            when (drawerVm.deleteFolder(folder.id)) {
                                FolderDeleteOutcome.Deleted -> {
                                    folderToDelete = null
                                    conversations.refresh()
                                }
                                FolderDeleteOutcome.Generating ->
                                    toaster.show(context.getString(R.string.chat_page_delete_folder_generating), type = ToastType.Warning)
                                FolderDeleteOutcome.Protected ->
                                    toaster.show(context.getString(R.string.chat_page_delete_folder_protected), type = ToastType.Warning)
                            }
                        }
                    }
                ) { Text(stringResource(R.string.chat_page_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { folderToDelete = null }) {
                    Text(stringResource(R.string.chat_page_cancel))
                }
            }
        )
    }

    // Move to Assistant Bottom Sheet (single or batch)
    if (showMoveToAssistantSheet) {
        val currentAssistantId = if (batchMove) {
            // When batching, the sources may cross assistants, and the currently opened session is used as a highlight reference.
            current.assistantId
        } else {
            conversationToMove?.assistantId
        }
        RikkaLawSheet(
            onDismissRequest = {
                showMoveToAssistantSheet = false
                conversationToMove = null
                batchMove = false
            },
            sheetState = bottomSheetState,
            title = stringResource(R.string.chat_page_move_to_assistant),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 400.dp)
                    .padding(horizontal = RikkaLawSheetPadding),
                verticalArrangement = Arrangement.spacedBy(RikkaLawSheetItemSpacing)
            ) {
                if (batchMove) {
                    Text(
                        text = stringResource(R.string.chat_page_selected_count, selectedIds.size),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(RikkaLawSheetItemSpacing),
                ) {
                    items(settings.assistants, key = { it.id }) { assistant ->
                        AssistantItem(
                            assistant = assistant,
                            isCurrentAssistant = assistant.id == currentAssistantId,
                            onClick = {
                                if (batchMove) {
                                    val ids = selectedIds.toList()
                                    if (ids.isNotEmpty()) {
                                        val movedCurrent = current.id in ids
                                        scope.launch {
                                            drawerVm.moveConversationsToAssistant(ids, assistant.id).join()
                                            // When the current session is moved, switch to the target assistant, which is consistent with single movement.
                                            if (movedCurrent) drawerVm.switchAssistant(assistant.id)
                                            bottomSheetState.hide()
                                            showMoveToAssistantSheet = false
                                            conversationToMove = null
                                            exitSelection()
                                            conversations.refresh()
                                        }
                                    }
                                } else {
                                    conversationToMove?.let { conversation ->
                                        vm.moveConversationToAssistant(conversation, assistant.id)
                                        scope.launch {
                                            bottomSheetState.hide()
                                            showMoveToAssistantSheet = false
                                            conversationToMove = null
                                        }
                                    }
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SelectionActionBar(
    count: Int,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
    onMove: () -> Unit,
    onCreateAndMove: () -> Unit,
    onMoveToAssistant: () -> Unit,
    capsule: Boolean = false,
) {
    val canAct = count > 0
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                // There is no outer card under the capsule path, and the multi-selection column has its own base plate to prevent the buttons from pressing directly on the wallpaper.
                if (capsule) {
                    Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(drawerCapsuleColor())
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                } else {
                    Modifier
                }
            ),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onCancel) {
                Text(stringResource(R.string.chat_page_exit_multi_select))
            }
            Text(
                text = stringResource(R.string.chat_page_selected_count, count),
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = onDelete,
                enabled = canAct,
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.error,
                ),
            ) {
                Icon(HugeIcons.Delete01, null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(
                    text = stringResource(R.string.chat_page_delete),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // The three actions are arranged in one line of equal width, and the font size is reduced to labelMedium, so that the complete copy can be placed in a narrow drawer.
            TextButton(
                onClick = onMove,
                enabled = canAct,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
            ) {
                Icon(HugeIcons.Folder01, null, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(3.dp))
                Text(
                    text = stringResource(R.string.chat_page_move_to_folder),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
            TextButton(
                onClick = onCreateAndMove,
                enabled = canAct,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
            ) {
                Icon(HugeIcons.FolderAdd, null, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(3.dp))
                Text(
                    text = stringResource(R.string.chat_page_create_folder),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
            TextButton(
                onClick = onMoveToAssistant,
                enabled = canAct,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
            ) {
                Icon(HugeIcons.LookTop, null, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(3.dp))
                Text(
                    text = stringResource(R.string.chat_page_move_to_assistant),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
    }
}

@Composable
private fun DrawerActions(
    navController: Navigator,
    modifier: Modifier = Modifier,
    capsule: Boolean = false,
) {
    // Two common entrances occupy one space each. Under the card path, the icon is at the top and the text is at the bottom; under the capsule path, a horizontal small capsule is synthesized
    // (icon + text), which is the same shape as the row of folder capsules below and the row of action capsules at the bottom.
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(if (capsule) 6.dp else 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DrawerShortcut(
            icon = HugeIcons.Search01,
            label = stringResource(R.string.chat_page_search_chats),
            onClick = { navController.navigate(Screen.MessageSearch) },
            modifier = Modifier.weight(1f),
            capsule = capsule,
        )
        DrawerShortcut(
            icon = HugeIcons.TransactionHistory,
            label = stringResource(R.string.chat_page_history),
            onClick = { navController.navigate(Screen.History) },
            modifier = Modifier.weight(1f),
            capsule = capsule,
        )
    }
}

@Composable
private fun DrawerShortcut(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    capsule: Boolean = false,
) {
    Surface(
        onClick = onClick,
        modifier = modifier
            .then(if (capsule) Modifier.height(40.dp) else Modifier)
            .semantics(mergeDescendants = true) {
                contentDescription = label
            },
        shape = if (capsule) DrawerCapsuleShape else MaterialTheme.shapes.medium,
        color = if (capsule) drawerCapsuleColor() else Color.Transparent,
    ) {
        if (capsule) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun DrawerSearchField(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val darkTheme = LocalDarkMode.current
    val hint = stringResource(R.string.chat_drawer_search_hint)
    val shape = RoundedCornerShape(16.dp)
     
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(46.dp)
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    listOf(
                        scheme.surfaceContainerHigh,
                        scheme.surfaceContainer,
                    )
                )
            )
            .border(
                width = 1.dp,
                color = scheme.outlineVariant.copy(alpha = if (darkTheme) 0.30f else 0.55f),
                shape = shape,
            )
            .clickable(onClick = onClick)
            .semantics { contentDescription = hint }
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            imageVector = HugeIcons.Search01,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = scheme.onSurfaceVariant,
        )
        Text(
            text = hint,
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun DrawerAction(
    modifier: Modifier = Modifier,
    icon: @Composable () -> Unit,
    label: String,
    contentDescription: String? = null,
    badgeCount: Int = 0,
    badgeNeedsAttention: Boolean = false,
    onClick: () -> Unit,
    capsule: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    val darkTheme = LocalDarkMode.current
    val badge: @Composable () -> Unit = {
        if (badgeCount > 0) {
            Badge(
                containerColor = if (badgeNeedsAttention) scheme.error else scheme.primary,
                contentColor = if (badgeNeedsAttention) scheme.onError else scheme.onPrimary,
            ) {
                Text(text = if (badgeCount > 99) "99+" else badgeCount.toString())
            }
        }
    }
    if (capsule) {
        Surface(
            onClick = onClick,
            modifier = modifier
                .then(Modifier.height(40.dp))
                .semantics(mergeDescendants = true) {
                    this.contentDescription = contentDescription ?: label
                },
            color = drawerCapsuleColor(),
            shape = DrawerCapsuleShape,
            contentColor = scheme.onSurface,
        ) {
            BadgedBox(badge = { badge() }) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(40.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    icon()
                }
            }
        }
    } else {
        Column(
            modifier = modifier
                .clip(RoundedCornerShape(14.dp))
                .clickable(onClick = onClick)
                .semantics(mergeDescendants = true) {
                    this.contentDescription = contentDescription ?: label
                }
                .padding(vertical = 4.dp)
                .widthIn(min = 40.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            BadgedBox(badge = { badge() }) {
                Surface(
                    modifier = Modifier.size(42.dp),
                    shape = CircleShape,
                    color = if (darkTheme) scheme.surfaceContainerHighest else scheme.surface,
                    contentColor = scheme.onSurface,
                    shadowElevation = 2.dp,
                    border = BorderStroke(
                        width = 1.dp,
                        color = scheme.outlineVariant.copy(alpha = if (darkTheme) 0.35f else 0.55f),
                    ),
                ) {
                    Box(
                        modifier = Modifier
                            .padding(11.dp)
                            .size(20.dp),
                    ) {
                        icon()
                    }
                }
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun FolderBar(
    folders: List<Folder>,
    protectedFolderId: Uuid?,
    selectedFolderId: Uuid?,
    onSelect: (Uuid?) -> Unit,
    onCreate: () -> Unit,
    onRename: (Folder) -> Unit,
    onDelete: (Folder) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        item {
            FolderChip(
                label = stringResource(R.string.chat_page_folder_default),
                selected = selectedFolderId == null,
                onClick = { onSelect(null) },
                onLongClick = {},
            )
        }
        items(folders) { folder ->
            var menuExpanded by remember { mutableStateOf(false) }
            Box {
                FolderChip(
                    label = folder.name,
                    icon = HugeIcons.Folder01,
                    selected = selectedFolderId == folder.id,
                    onClick = { onSelect(folder.id) },
                    onLongClick = { menuExpanded = true },
                )
                // P2-23 (D7) - the sub-agent archive folder cannot be deleted while it
                // holds conversations; the option is absent rather than failing on tap.
                val folderItems = buildList {
                    add(
                        AppMenuEntry(
                            text = stringResource(R.string.chat_page_rename),
                            icon = HugeIcons.PencilEdit01,
                            onClick = { onRename(folder) },
                        )
                    )
                    if (folder.id != protectedFolderId) {
                        add(
                            AppMenuEntry(
                                text = stringResource(R.string.chat_page_delete),
                                icon = HugeIcons.Delete01,
                                onClick = { onDelete(folder) },
                            )
                        )
                    }
                }
                AppDropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                    items = folderItems,
                )
            }
        }
        item {
            FolderChip(
                label = stringResource(R.string.chat_page_folder_add),
                icon = HugeIcons.FolderAdd,
                selected = false,
                onClick = onCreate,
                onLongClick = {},
            )
        }
    }
}

@Composable
private fun FolderChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    icon: ImageVector? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val accent = scheme.primary
    Surface(
        shape = CircleShape,
        color = if (selected) accent.copy(alpha = 0.14f) else Color.Transparent,
        contentColor = if (selected) accent else scheme.onSurfaceVariant,
        border = if (selected) {
            BorderStroke(1.dp, accent.copy(alpha = 0.30f))
        } else {
            null
        },
        modifier = Modifier
            .clip(CircleShape)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (icon != null) {
                Icon(icon, null, modifier = Modifier.size(14.dp))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun AssistantItem(
    assistant: Assistant,
    isCurrentAssistant: Boolean,
    onClick: () -> Unit
) {
    RikkaLawSheetRow(
        title = assistant.name.ifBlank { stringResource(R.string.assistant_page_default_assistant) },
        subtitle = if (isCurrentAssistant) {
            stringResource(R.string.assistant_page_current_assistant)
        } else {
            null
        },
        selected = isCurrentAssistant,
        onClick = onClick,
        leading = {
            AssistantAvatar(
                assistant = assistant,
                name = assistant.name,
                onUpdate = {},
                modifier = Modifier.size(32.dp),
            )
        },
    )
}

/**
 * Drawer control capsule.
 *
 * The drawer's functional area is no longer a card covering the list: identity, entry, folder, and bottom actions are all small capsules.
 * Drops directly onto the matte panel. The shape is only defined here once, controls outside of both paths are taken from here.
 */
private val DrawerCapsuleShape = RoundedCornerShape(percent = 50)

/** Capsule base color. One stop lighter than the panel, but without the stroke and shadow - it shouldn't read as a card anymore. */
@Composable
private fun drawerCapsuleColor(): Color = MaterialTheme.colorScheme.surfaceContainerHighest

/**
 * Make the list fade out at the segment where the top/bottom controls are.
 *
 * After the card is removed, the text rolled over will directly pass through the gap between the capsules. DstIn is used here to only erase the pixels of the list itself.
 * So you don’t need to know whether the back is a solid color panel or a photo wallpaper; cover it with a layer of gradient color, and it will become
 * That white mist I've seen at the top of the chat page before.
 */
private fun Modifier.drawerFadeEdges(topFade: Dp, bottomFade: Dp): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        if (size.height <= 0f) return@drawWithContent
        val top = topFade.toPx().coerceIn(0f, size.height)
        val bottom = bottomFade.toPx().coerceIn(0f, size.height)
        if (top <= 0f && bottom <= 0f) return@drawWithContent
        val end = (size.height - bottom).coerceIn(top, size.height)
        drawRect(
            brush = Brush.verticalGradient(
                0f to Color.Transparent,
                top / size.height to Color.White,
                end / size.height to Color.White,
                1f to Color.Transparent,
            ),
            blendMode = BlendMode.DstIn,
        )
    }
