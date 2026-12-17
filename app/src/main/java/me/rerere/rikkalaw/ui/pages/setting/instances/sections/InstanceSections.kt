package me.rerere.rikkalaw.ui.pages.setting.instances.sections

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.rerere.rikkalaw.R
import me.rerere.rikkalaw.data.ai.tools.local.PermissionHelper
import me.rerere.rikkalaw.data.ssh.SshHostDraft
import me.rerere.rikkalaw.ui.pages.extensions.workspace.InstallRootfsDialog
import me.rerere.rikkalaw.ui.pages.extensions.workspace.WorkspaceDetailVM
import me.rerere.rikkalaw.ui.pages.setting.SettingSshViewModel
import me.rerere.rikkalaw.ui.pages.setting.SshHostEditorSheet
import me.rerere.rikkalaw.ui.pages.setting.toDraft
import me.rerere.rikkalaw.ui.theme.CustomColors
import me.rerere.workspace.WorkspaceShellStatus
import org.koin.androidx.compose.koinViewModel
import org.koin.core.parameter.parametersOf

/**
 * The configuration section of "this instance" in the instance details page.
 *
 * Differences from the first batch of P5 (Termux): Termux has only one instance and the configuration is a screen of knobs, so the whole piece was moved over;
 * The three companies here each have their own "own world" - the SSH host is a line of Room records, and the workspace is a line of Room records + rootfs
 * The installation machine and App host are a set of system authorizations. So these three sections **only render the current instance**, and additions, deletions/browsing remain in the original
 * List page (that's "manage all", not "configure this one") to avoid splitting the CRUD page in half.
 *
 * All three sections only read the existing ViewModel/system state and do not introduce new state owners.
 */

// ---------------------------------------------------------------- SSH

@Composable
fun SshInstanceSection(hostName: String) {
    val vm: SettingSshViewModel = koinViewModel()
    val hosts by vm.hosts.collectAsStateWithLifecycle()
    val testing by vm.testingName.collectAsStateWithLifecycle()
    val testResult by vm.testResult.collectAsStateWithLifecycle()

    var editing by remember { mutableStateOf<SshHostDraft?>(null) }
    var confirmingDelete by remember { mutableStateOf(false) }

    LaunchedEffect(hostName) { vm.refresh() }

    val host = hosts.firstOrNull { it.name == hostName }
    if (host == null) {
        Text(
            text = stringResource(R.string.instances_missing),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(4.dp),
        )
        return
    }

    val result = testResult?.takeIf { it.first == hostName }?.second

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            ListItem(
                headlineContent = { Text(stringResource(R.string.instances_ssh_address)) },
                supportingContent = { Text("${host.user}@${host.host}:${host.port}") },
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.instances_ssh_auth)) },
                supportingContent = {
                    Text(
                        if (!host.privateKey.isNullOrBlank()) {
                            stringResource(R.string.instances_ssh_auth_key)
                        } else {
                            stringResource(R.string.instances_ssh_auth_password)
                        },
                    )
                },
            )
            if (testing == hostName) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
            }
            result?.let {
                Text(
                    text = if (it.ok) {
                        stringResource(R.string.instances_ssh_test_ok)
                    } else {
                        stringResource(R.string.instances_ssh_test_failed, it.errorCode ?: (it.detail ?: "?"))
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (it.ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(onClick = { editing = host.toDraft() }) {
                    Text(stringResource(R.string.instances_ssh_edit))
                }
                OutlinedButton(onClick = { vm.test(host) }, enabled = testing != hostName) {
                    Text(stringResource(R.string.instances_ssh_test))
                }
                OutlinedButton(onClick = { confirmingDelete = true }) {
                    Text(stringResource(R.string.common_delete))
                }
            }
        }
    }

    editing?.let { draft ->
        SshHostEditorSheet(
            initialDraft = draft,
            existingNames = hosts.map { it.name }.toSet(),
            onDismiss = { editing = null },
            onSave = { saved ->
                vm.save(saved)
                editing = null
            },
        )
    }

    if (confirmingDelete) {
        AlertDialog(
            onDismissRequest = { confirmingDelete = false },
            title = { Text(stringResource(R.string.instances_ssh_delete_title)) },
            text = { Text(stringResource(R.string.instances_ssh_delete_body, hostName)) },
            confirmButton = {
                TextButton(onClick = {
                    vm.delete(host)
                    confirmingDelete = false
                }) { Text(stringResource(R.string.common_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmingDelete = false }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }
}

// ---------------------------------------------------------------- Workspace

@Composable
fun WorkspaceInstanceSection(workspaceId: String) {
    val vm: WorkspaceDetailVM = koinViewModel(parameters = { parametersOf(workspaceId) })
    val state by vm.state.collectAsStateWithLifecycle()
    val progress by vm.installProgress.collectAsStateWithLifecycle()
    val installError by vm.installError.collectAsStateWithLifecycle()

    var showInstallDialog by remember { mutableStateOf(false) }

    val workspace = state.workspace
    if (workspace == null) {
        Text(
            text = stringResource(R.string.instances_missing),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(4.dp),
        )
        return
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            ListItem(
                headlineContent = { Text(stringResource(R.string.instances_workspace_root)) },
                supportingContent = { Text(workspace.root) },
            )
            progress?.let { p ->
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
                Text(
                    text = "${p.stage.name} ${p.bytesRead} / ${p.totalBytes ?: 0}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
            installError?.let { error ->
                Text(
                    text = stringResource(R.string.instances_workspace_error, error),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = { showInstallDialog = true },
                    enabled = progress == null,
                ) {
                    Text(
                        stringResource(
                            if (workspace.shellStatus == WorkspaceShellStatus.READY.name) {
                                R.string.instances_workspace_reinstall
                            } else {
                                R.string.instances_workspace_install
                            },
                        ),
                    )
                }
            }
        }
    }

    if (showInstallDialog) {
        InstallRootfsDialog(
            workspace = workspace,
            onDismiss = { showInstallDialog = false },
            onConfirm = { url ->
                vm.installRootfs(url)
                showInstallDialog = false
            },
        )
    }
}

// ---------------------------------------------------------------- App host

/**
 * Authorization interface of App host. **Not** embedded here Settings → Permissions full page: that is a table that manages all system permissions,
 * And this section only answers "What else can this instance do now?" The state is read locally and refreshed with every reorganization (very cheap).
 */
@Composable
fun AppHostInstanceSection() {
    val context = LocalContext.current

    val storage = PermissionHelper.hasAllFilesAccess(context)
    val accessibility = PermissionHelper.hasAccessibilityService(context)
    val notifications = PermissionHelper.hasNotificationListener(context)

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            PermissionRow(
                title = stringResource(R.string.instances_perm_storage),
                granted = storage,
                onOpen = { context.startActivity(PermissionHelper.allFilesAccessIntent(context).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) },
            )
            PermissionRow(
                title = stringResource(R.string.instances_perm_accessibility),
                granted = accessibility,
                onOpen = { context.startActivity(PermissionHelper.accessibilitySettingsIntent().addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) },
            )
            PermissionRow(
                title = stringResource(R.string.instances_perm_notifications),
                granted = notifications,
                onOpen = { context.startActivity(PermissionHelper.notificationListenerSettingsIntent().addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) },
            )
        }
    }
}

@Composable
private fun PermissionRow(
    title: String,
    granted: Boolean,
    onOpen: () -> Unit,
) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = {
            Text(
                if (granted) stringResource(R.string.instances_perm_granted)
                else stringResource(R.string.instances_perm_missing),
                color = if (granted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            )
        },
        trailingContent = {
            TextButton(onClick = onOpen) { Text(stringResource(R.string.instances_action_open)) }
        },
        colors = androidx.compose.material3.ListItemDefaults.colors(
            containerColor = CustomColors.topBarColors.containerColor,
        ),
    )
}
