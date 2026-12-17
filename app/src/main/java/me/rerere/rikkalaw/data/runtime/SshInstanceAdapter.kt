package me.rerere.rikkalaw.data.runtime

import android.content.Context
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.rikkalaw.data.ai.tools.local.SshAuth
import me.rerere.rikkalaw.data.ai.tools.local.execOneShot
import me.rerere.rikkalaw.data.ai.tools.local.isUsable
import me.rerere.rikkalaw.data.db.entity.SshHostEntity
import me.rerere.rikkalaw.data.repository.SshHostRepository
import java.util.concurrent.atomic.AtomicReference

/**
 * SSH hosts: one instance per line, key is the hostname (the primary key of `ssh_hosts`).
 *
 * Previously it had no state - the settings page always looked fine and only failed when called. The value here is to put "haven't tried it"
 * Separate from "Unavailable": [InstanceState.Unavailable] The one with recovery only says "Not yet verified",
 *Real failures with specific reasons.
 *
 * The probe is the only place connected to the Internet (`probe`), protected by TTL and solo flight of [InstanceRegistry],
 * List scrolling never triggers it.
 */
class SshInstanceAdapter(
    private val context: Context,
    private val repository: SshHostRepository,
    private val clock: () -> Long = System::currentTimeMillis,
) : InstanceAdapter {

    override val kind: InstanceKind = InstanceKind.SSH

    private val verifiedAt = MutableStateFlow<Map<String, Long>>(emptyMap())
    private val lastErrors = MutableStateFlow<Map<String, String>>(emptyMap())

    override fun observe(): Flow<List<RuntimeInstance>> =
        combine(repository.listFlow(), verifiedAt, lastErrors) { hosts, verified, errors ->
            hosts.map { host ->
                toInstance(
                    host = host,
                    verifiedAtMs = verified[host.name],
                    lastError = errors[host.name],
                    lastProbeAt = null,
                )
            }
        }

    override suspend fun probe(id: InstanceId?): List<RuntimeInstance> {
        val hosts = repository.listFlow().first().filter { id == null || it.name == id.key }
        val now = clock()
        return hosts.map { host -> probeHost(host, now) }
    }

    override fun backedToolNames(): Set<String> = setOf(
        "ssh_exec",
        "ssh_exec_saved",
        "ssh_upload",
        "ssh_download",
        "save_ssh_host",
        "list_ssh_hosts",
        "delete_ssh_host",
        "forget_ssh_host_key",
    )

    private suspend fun probeHost(host: SshHostEntity, now: Long): RuntimeInstance {
        val auth = SshAuth(
            password = host.password,
            privateKey = host.privateKey,
            passphrase = host.passphrase,
        )
        if (!auth.isUsable()) {
            return toInstance(host, verifiedAtMs = null, lastError = null, lastProbeAt = now)
        }

        val result = runCatching {
            execOneShot(
                context = context,
                host = host.host,
                port = host.port,
                user = host.user,
                auth = auth,
                command = "true",
                timeoutMs = PROBE_TIMEOUT_MS,
                sessionRef = AtomicReference(),
            )
        }.getOrElse { error -> return failed(host, describe(error.message.orEmpty()), now) }

        val error = result["error"]?.jsonPrimitive?.contentOrNull
        if (error != null) {
            return failed(host, describe(error), now)
        }

        verifiedAt.update { it + (host.name to now) }
        lastErrors.update { it - host.name }
        return toInstance(host, verifiedAtMs = now, lastError = null, lastProbeAt = now)
    }

    private fun failed(host: SshHostEntity, message: String, now: Long): RuntimeInstance {
        lastErrors.update { it + (host.name to message) }
        return toInstance(host, verifiedAtMs = null, lastError = message, lastProbeAt = now)
    }

    private fun toInstance(
        host: SshHostEntity,
        verifiedAtMs: Long?,
        lastError: String?,
        lastProbeAt: Long?,
    ): RuntimeInstance {
        val hasCredential = !host.password.isNullOrBlank() || !host.privateKey.isNullOrBlank()
        val state = InstanceStateMappers.ssh(hasCredential, verifiedAtMs, lastError)
        return RuntimeInstance(
            id = InstanceId(InstanceKind.SSH, host.name),
            displayName = host.name,
            subtitle = "${host.user}@${host.host}:${host.port}",
            state = state,
            capabilities = if (state is InstanceState.Ready) {
                setOf(Capability.SHELL_EXEC, Capability.REMOTE_NET)
            } else {
                emptySet()
            },
            lastProbeAt = lastProbeAt,
            lastError = lastError,
        )
    }

    /** Translate the tool layer's structured errors into one sentence; the real recovery copy is in [InstanceStateMappers.ssh]. */
    private fun describe(error: String): String = when {
        error == "timeout" -> "Connection timeout"
        error.contains("auth", ignoreCase = true) -> "Authentication failed: Password or private key rejected"
        error.contains("host_key", ignoreCase = true) -> "The host fingerprint changes. You need to first confirm whether this is the same machine."
        error.contains("unreachable", ignoreCase = true) -> "Network unreachable"
        error.isBlank() -> "Connection failed"
        else -> "Connection failed: $error"
    }

    private companion object {
        /** The detection only requires handshake + `true`. If it takes more than 6 s, it is basically a network problem. There is no need to make the user wait for 30 s. */
        const val PROBE_TIMEOUT_MS = 6_000
    }
}
