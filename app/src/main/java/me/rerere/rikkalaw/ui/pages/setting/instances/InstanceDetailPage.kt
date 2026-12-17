package me.rerere.rikkalaw.ui.pages.setting.instances

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import me.rerere.rikkalaw.R
import me.rerere.rikkalaw.Screen
import me.rerere.rikkalaw.data.runtime.InstanceId
import me.rerere.rikkalaw.data.runtime.InstanceKind
import me.rerere.rikkalaw.data.runtime.InstanceRegistry
import me.rerere.rikkalaw.data.runtime.InstanceState
import me.rerere.rikkalaw.data.runtime.RuntimeInstance
import me.rerere.rikkalaw.ui.components.nav.BackButton
import me.rerere.rikkalaw.ui.pages.setting.instances.sections.AppHostInstanceSection
import me.rerere.rikkalaw.ui.pages.setting.instances.sections.SshInstanceSection
import me.rerere.rikkalaw.ui.pages.setting.instances.sections.WorkspaceInstanceSection
import me.rerere.rikkalaw.ui.pages.setting.termux.SettingTermuxViewModel
import me.rerere.rikkalaw.ui.pages.setting.termux.TermuxSettingsSections
import me.rerere.rikkalaw.ui.context.LocalNavController
import me.rerere.rikkalaw.ui.theme.CustomColors
import me.rerere.rikkalaw.utils.plus
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject

/**
 * Details of an instance: status, repair actions, which tools it supports, and access to detailed configuration of that backend.
 *
 * Here we deliberately do not copy the configuration forms of each backend (Termux’s 6 knobs, SSH credentials, rootfs installation panel):
 * Those pages have been written and each has a state machine, and P5 just moved them in as sections. This page first solves "see + fix it",
 * Avoid rewriting five sets of mature logic just to unify the appearance.
 */
@Composable
fun InstanceDetailPage(kindName: String, key: String) {
    val registry: InstanceRegistry = koinInject()
    val navController = LocalNavController.current
    val instances by registry.instances.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }

    val kind = remember(kindName) { runCatching { InstanceKind.valueOf(kindName) }.getOrNull() }
    val id = kind?.let { InstanceId(it, key) }
    val instance = id?.let { target -> instances.firstOrNull { it.id == target } }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    Scaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(instance?.displayName ?: kind?.label ?: kindName) },
                navigationIcon = { BackButton() },
                scrollBehavior = scrollBehavior,
                colors = CustomColors.topBarColors,
            )
        },
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = CustomColors.topBarColors.containerColor,
    ) { innerPadding ->
        if (instance == null || id == null || kind == null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(24.dp),
            ) {
                Text(
                    text = stringResource(R.string.instances_missing),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            return@Scaffold
        }

        val actions = registry.actions(id)
        val tools = registry.backedToolNames(kind)

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = innerPadding + PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "status") {
                StatusCard(
                    instance = instance,
                    checking = checking,
                    onRecheck = {
                        if (!checking) {
                            checking = true
                            scope.launch {
                                try {
                                    registry.refresh(id, force = true)
                                } finally {
                                    checking = false
                                }
                            }
                        }
                    },
                )
            }

            // Each of the three companies has its own "own world": this section only renders the **current instance**, and additions, deletions and browsing remain in the original
            // List page (that's "manage all", not "configure this one"). See the description of InstanceSections.
            when (kind) {
                InstanceKind.APP_HOST -> item(key = "app-host") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SectionTitle(stringResource(R.string.instances_section_permissions))
                        AppHostInstanceSection()
                    }
                }

                InstanceKind.SSH -> item(key = "ssh-host") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SectionTitle(stringResource(R.string.instances_section_settings))
                        SshInstanceSection(key)
                    }
                }

                InstanceKind.WORKSPACE -> item(key = "workspace-rootfs") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SectionTitle(stringResource(R.string.instances_section_settings))
                        WorkspaceInstanceSection(key)
                    }
                }

                InstanceKind.TERMUX, InstanceKind.SHIZUKU -> Unit
            }

            // The six knobs of Termux are directly embedded here, instead of another jump to "open settings":
            // Both entries render the same combination of TermuxSettingsSections.
            if (kind == InstanceKind.TERMUX) {
                item(key = "termux-settings") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SectionTitle(stringResource(R.string.instances_section_settings))
                        val termuxVm: SettingTermuxViewModel = koinViewModel()
                        TermuxSettingsSections(vm = termuxVm, scrollable = false)
                    }
                }
            }

            if (actions.isNotEmpty()) {
                item(key = "actions-title") { SectionTitle(stringResource(R.string.instances_section_actions)) }
                items(actions, key = { it.id }) { action ->
                    OutlinedButton(
                        onClick = { scope.launch { registry.invoke(id, action.id) } },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(action.label)
                    }
                }
            }

            // This line is only given to backends with independent pages: Termux / Shizuku has been included in the entire page.
            destinationFor(kind, key)?.let { target ->
                item(key = "settings") {
                    FilledTonalButton(
                        onClick = { navController.navigate(target) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.instances_open_settings))
                    }
                }
            }

            if (tools.isNotEmpty()) {
                item(key = "tools-title") { SectionTitle(stringResource(R.string.instances_section_tools)) }
                item(key = "tools") {
                    Text(
                        text = tools.sorted().joinToString("\n"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            item(key = "serial") {
                Text(
                    text = id.serial,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline,
                )
            }
        }
    }
}

@Composable
private fun StatusCard(
    instance: RuntimeInstance,
    checking: Boolean,
    onRecheck: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = instance.id.kind.label,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(8.dp))
                StatusLabel(instance.state)
            }

            Text(text = stateSentence(instance.state), style = MaterialTheme.typography.bodyMedium)

            stateRecovery(instance.state)?.let { recovery ->
                Text(
                    text = recovery,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Text(
                text = instance.lastProbeAt
                    ?.let { stringResource(R.string.instances_last_checked, formatProbeTime(it)) }
                    ?: stringResource(R.string.instances_probe_never),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline,
            )

            Row(verticalAlignment = Alignment.CenterVertically) {
                FilledTonalButton(onClick = onRecheck, enabled = !checking) {
                    Text(stringResource(R.string.instances_action_recheck))
                }
                if (checking) {
                    Spacer(Modifier.width(12.dp))
                    CircularProgressIndicator(strokeWidth = 2.dp)
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

private fun stateSentence(state: InstanceState): String = when (state) {
    is InstanceState.Ready -> "Ready: Now ready for use."
    is InstanceState.NeedsSetup -> state.why
    is InstanceState.Busy -> state.label
    is InstanceState.Unavailable -> state.why
}

private fun stateRecovery(state: InstanceState): String? = when (state) {
    is InstanceState.NeedsSetup -> null
    is InstanceState.Unavailable -> state.recovery
    else -> null
}

private fun destinationFor(kind: InstanceKind, key: String): Screen? = when (kind) {
    InstanceKind.APP_HOST -> Screen.SettingPermissions
    // The configuration is already on this page, there is no second place to go.
    InstanceKind.SHIZUKU, InstanceKind.TERMUX -> null
    InstanceKind.SSH -> Screen.SettingSsh
    InstanceKind.WORKSPACE -> Screen.WorkspaceDetail(key)
}

private fun formatProbeTime(epochMs: Long): String {
    val format = java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault())
    return format.format(java.util.Date(epochMs))
}
