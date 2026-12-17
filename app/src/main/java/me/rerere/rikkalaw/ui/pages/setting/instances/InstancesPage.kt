package me.rerere.rikkalaw.ui.pages.setting.instances

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ComputerTerminal01
import me.rerere.hugeicons.stroke.Console
import me.rerere.hugeicons.stroke.FilterHorizontal
import me.rerere.hugeicons.stroke.Folder01
import me.rerere.hugeicons.stroke.Tick02
import me.rerere.hugeicons.stroke.ServerStack01
import me.rerere.hugeicons.stroke.SmartPhone01
import me.rerere.rikkalaw.R
import me.rerere.rikkalaw.Screen
import me.rerere.rikkalaw.data.ai.tools.InstanceFilterMode
import me.rerere.rikkalaw.data.runtime.InstanceKind
import me.rerere.rikkalaw.data.runtime.InstanceState
import me.rerere.rikkalaw.data.runtime.RuntimeInstance
import me.rerere.rikkalaw.ui.components.nav.BackButton
import me.rerere.rikkalaw.ui.context.LocalNavController
import me.rerere.rikkalaw.ui.theme.CustomColors
import me.rerere.rikkalaw.utils.plus
import org.koin.androidx.compose.koinViewModel

/**
 * Settings → Run Instance.
 *
 * This page replaces the three old entries (Shizuku/Termux in Permissions, SSH in Connections, and Workspace in Extensions):
 * For the same question "Where does my command run?", there used to be three paths to remember, but now there is only one. One row per backend, status is
 * One of the four states of [InstanceState], click on it for details and repair actions.
 *
 * Deliberately not doing any probing here: the list is read-only for [me.rerere.rikkalaw.data.runtime.InstanceRegistry]
 * Cache, network/startup process checks only occur in the "Recheck" on the details page or the one-time "All Checks" at the top of this page.
 */
@Composable
fun InstancesPage(vm: InstancesVM = koinViewModel()) {
    val navController = LocalNavController.current
    val instances by vm.instances.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val filterMode by vm.filterMode.collectAsStateWithLifecycle()
    var showFilterDialog by remember { mutableStateOf(false) }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    Scaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.instances_page_title)) },
                navigationIcon = { BackButton() },
                scrollBehavior = scrollBehavior,
                colors = CustomColors.topBarColors,
                actions = {
                    TextButton(onClick = { vm.refreshAll() }) {
                        Text(stringResource(R.string.instances_action_check_all))
                    }
                },
            )
        },
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = CustomColors.topBarColors.containerColor,
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = innerPadding + PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            InstanceKind.entries.forEach { kind ->
                val rows = instances.filter { it.id.kind == kind }
                if (rows.isEmpty()) return@forEach

                item(key = "header-${kind.name}") {
                    SectionHeader(text = kind.label)
                }
                items(rows, key = { it.id.serial }) { instance ->
                    InstanceRow(
                        instance = instance,
                        checking = instance.id.serial in busy,
                        onClick = {
                            navController.navigate(
                                Screen.InstanceDetail(instance.id.kind.name, instance.id.key),
                            )
                        },
                    )
                }
            }

            item(key = "header-manage") {
                SectionHeader(text = stringResource(R.string.instances_section_manage))
            }
            item(key = "manage-ssh") {
                ListItem(
                    modifier = Modifier.clickable { navController.navigate(Screen.SettingSsh) },
                    leadingContent = { Icon(HugeIcons.ServerStack01, null) },
                    headlineContent = { Text(stringResource(R.string.instances_manage_ssh)) },
                    supportingContent = { Text(stringResource(R.string.instances_manage_ssh_desc)) },
                    colors = ListItemDefaults.colors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    ),
                )
            }
            item(key = "filter") {
                ListItem(
                    modifier = Modifier.clickable { showFilterDialog = true },
                    leadingContent = { Icon(HugeIcons.FilterHorizontal, null) },
                    headlineContent = { Text(stringResource(R.string.instances_filter_title)) },
                    supportingContent = { Text(filterModeDescription(filterMode)) },
                    colors = ListItemDefaults.colors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    ),
                )
            }
            item(key = "manage-workspaces") {
                ListItem(
                    modifier = Modifier.clickable { navController.navigate(Screen.Workspaces) },
                    leadingContent = { Icon(HugeIcons.Folder01, null) },
                    headlineContent = { Text(stringResource(R.string.instances_manage_workspaces)) },
                    supportingContent = { Text(stringResource(R.string.instances_manage_workspaces_desc)) },
                    colors = ListItemDefaults.colors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    ),
                )
            }
        }
    }

    if (showFilterDialog) {
        FilterModeDialog(
            current = filterMode,
            onSelect = { mode ->
                vm.setFilterMode(mode)
                showFilterDialog = false
            },
            onDismiss = { showFilterDialog = false },
        )
    }
}

/**
 * Three levels of cutting. The default is the middle one, and the copy should make it clear at a glance that "this will not make the tool disappear out of thin air."
 */
@Composable
private fun FilterModeDialog(
    current: InstanceFilterMode,
    onSelect: (InstanceFilterMode) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.instances_filter_dialog_title)) },
        text = {
            Column {
                InstanceFilterMode.entries.forEach { mode ->
                    val label = when (mode) {
                        InstanceFilterMode.OFF -> stringResource(R.string.instances_filter_off)
                        InstanceFilterMode.ABSENT_ONLY -> stringResource(R.string.instances_filter_absent)
                        InstanceFilterMode.NOT_READY -> stringResource(R.string.instances_filter_not_ready)
                    }
                    ListItem(
                        modifier = Modifier.clickable { onSelect(mode) },
                        headlineContent = { Text(label) },
                        supportingContent = { Text(filterModeDescription(mode)) },
                        trailingContent = {
                            if (mode == current) {
                                Icon(HugeIcons.Tick02, contentDescription = null)
                            }
                        },
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) }
        },
    )
}

@Composable
private fun InstanceRow(
    instance: RuntimeInstance,
    checking: Boolean,
    onClick: () -> Unit,
) {
    ListItem(
        modifier = Modifier.clickable(onClick = onClick),
        leadingContent = { Icon(iconFor(instance.id.kind), contentDescription = null) },
        headlineContent = { Text(instance.displayName) },
        supportingContent = { Text(instance.subtitle) },
        trailingContent = {
            if (checking) {
                CircularProgressIndicator(modifier = Modifier.padding(4.dp), strokeWidth = 2.dp)
            } else {
                StatusLabel(instance.state)
            }
        },
        colors = ListItemDefaults.colors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    )
}

/** Four states → four words. NeedsSetup and Unavailable use different colors: one "just do it in one step" and one "check the reason". */
@Composable
internal fun StatusLabel(state: InstanceState) {
    val (text, color) = when (state) {
        is InstanceState.Ready -> stringResource(R.string.instances_state_ready) to MaterialTheme.colorScheme.primary
        is InstanceState.NeedsSetup -> stringResource(R.string.instances_state_needs_setup) to MaterialTheme.colorScheme.secondary
        is InstanceState.Busy -> state.label to MaterialTheme.colorScheme.secondary
        is InstanceState.Unavailable -> stringResource(R.string.instances_state_unavailable) to MaterialTheme.colorScheme.outline
    }
    Text(text = text, style = MaterialTheme.typography.labelMedium, color = color)
}

@Composable
private fun filterModeDescription(mode: InstanceFilterMode): String = when (mode) {
    InstanceFilterMode.OFF -> stringResource(R.string.instances_filter_off_desc)
    InstanceFilterMode.ABSENT_ONLY -> stringResource(R.string.instances_filter_absent_desc)
    InstanceFilterMode.NOT_READY -> stringResource(R.string.instances_filter_not_ready_desc)
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 4.dp),
    )
}

private fun iconFor(kind: InstanceKind) = when (kind) {
    InstanceKind.APP_HOST -> HugeIcons.SmartPhone01
    InstanceKind.SHIZUKU -> HugeIcons.Console
    InstanceKind.WORKSPACE -> HugeIcons.Folder01
    InstanceKind.SSH -> HugeIcons.ServerStack01
    InstanceKind.TERMUX -> HugeIcons.ComputerTerminal01
}
