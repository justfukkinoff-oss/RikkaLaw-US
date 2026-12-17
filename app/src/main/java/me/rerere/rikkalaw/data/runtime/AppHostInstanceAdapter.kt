package me.rerere.rikkalaw.data.runtime

import android.content.Context
import android.content.Intent
import android.os.Process
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import me.rerere.rikkalaw.data.ai.tools.local.PermissionHelper

/**
 * App Host: What this app's own uid can do on the device.
 *
 * It was not an object before - it had no status, no entrance, and could not be physically examined. It could only rely on "gated group + doctor page handwritten mapping"
 * Indirect expression. Give it an identity here, but deliberately don't compress it into a boolean: accessibility, storage, and notification reading are independent of each other.
 * Authorization, any missing item should not make the whole piece red.
 */
class AppHostInstanceAdapter(
    private val context: Context,
    private val clock: () -> Long = System::currentTimeMillis,
) : InstanceAdapter {

    override val kind: InstanceKind = InstanceKind.APP_HOST

    private val version = MutableStateFlow(0L)

    override fun observe(): Flow<List<RuntimeInstance>> = version.map { build(lastProbeAt = null) }

    override suspend fun probe(id: InstanceId?): List<RuntimeInstance> = build(lastProbeAt = clock())

    /**
     * The App host does not have a shell, and its tool surface is the "device capabilities" family. Only the most commonly used entrances are listed here.
     * Don't try to exhaustively list 140 tools - the details page should answer "What can this instance do", not copy another directory.
     */
    override fun backedToolNames(): Set<String> = setOf(
        "read_window_tree",
        "take_screenshot",
        "tap",
        "swipe",
        "read_file",
        "list_files",
        "write_text_file",
    )

    override fun actions(id: InstanceId): List<InstanceAction> =
        listOf(
            InstanceAction(
                id = ACTION_OPEN_PERMISSIONS,
                label = "Open permission settings",
                step = SetupStep.GRANT_PERMISSION,
            ),
            InstanceAction(
                id = ACTION_OPEN_ACCESSIBILITY,
                label = "Turn on accessibility settings",
                step = SetupStep.ENABLE_FEATURE,
            ),
        )

    override suspend fun invoke(id: InstanceId, actionId: String): ActionResult = when (actionId) {
        ACTION_OPEN_PERMISSIONS ->
            launch(PermissionHelper.allFilesAccessIntent(context), "\"All file access\" turned on")

        ACTION_OPEN_ACCESSIBILITY ->
            launch(PermissionHelper.accessibilitySettingsIntent(), "Accessibility settings turned on")

        else -> ActionResult.Unsupported
    }

    override fun invalidate() {
        version.update { it + 1 }
    }

    private fun build(lastProbeAt: Long?): List<RuntimeInstance> {
        val capabilities = InstanceStateMappers.appHostCapabilities(
            accessibilityEnabled = PermissionHelper.hasAccessibilityService(context),
            allFilesAccess = PermissionHelper.hasAllFilesAccess(context),
        )
        return listOf(
            RuntimeInstance(
                id = InstanceId.local(InstanceKind.APP_HOST),
                displayName = "App host",
                subtitle = "${InstanceStateMappers.appHostSubtitle(capabilities)} · uid ${Process.myUid()}",
                state = InstanceStateMappers.appHost(capabilities),
                capabilities = capabilities,
                lastProbeAt = lastProbeAt,
            ),
        )
    }

    private fun launch(intent: Intent, message: String): ActionResult = runCatching {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        ActionResult.Launched(message)
    }.getOrElse { ActionResult.Failed(it.message ?: "Unable to open system interface") }

    companion object {
        const val ACTION_OPEN_PERMISSIONS = "open_permissions"
        const val ACTION_OPEN_ACCESSIBILITY = "open_accessibility"
    }
}
