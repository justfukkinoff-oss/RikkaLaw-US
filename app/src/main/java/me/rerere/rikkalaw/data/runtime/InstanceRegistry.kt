package me.rerere.rikkalaw.data.runtime

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The shelf life of detection results.
 *
 * Grading is not a slap on the head: `observe()` is already in the local state, and `probe()` will not connect to the Internet or start a process. SSH handshake is the most expensive
 * (1–3 s, longer timeout), so 5 minutes; the workspace needs to pull up proot, 2 minutes; Shizuku is just a binder call,
 * 1 minute; App hosting is purely local and considered always fresh.
 */
object ProbeTtl {
    fun forKind(kind: InstanceKind): Long = when (kind) {
        InstanceKind.APP_HOST -> 0L
        InstanceKind.SHIZUKU -> 60_000L
        InstanceKind.WORKSPACE -> 120_000L
        InstanceKind.SSH -> 300_000L
        InstanceKind.TERMUX -> 120_000L
    }

    fun isFresh(kind: InstanceKind, probedAtMs: Long?, nowMs: Long): Boolean {
        if (probedAtMs == null) return false
        val ttl = forKind(kind)
        if (ttl <= 0L) return true
        return nowMs - probedAtMs < ttl
    }
}

/**
 * Unique state truth value for five backends.
 *
 * The page, physical examination, door control, and prompt words are all read from here. **Do not ask the backend separately**: Otherwise, "the setting page is green and the scheduled task is red" will appear.
 *
 * Two concurrency rules:
 * - Concurrency [refresh] of the same instance only really probes once (single flight), and subsequent ones will wait for the result of the first one.
 * - Press [ProbeTtl] to keep the detection results fresh; [force] will ignore the TTL (the user clicks "Re-detect").
 *
 * [scope] should be a process-level scope (`AppScope` in Koin), not a page scope: the instance state belongs to the entire application,
 * The headless path (Telegram / cron / workflow / subagent) must read the same copy.
 */
class InstanceRegistry(
    private val adapters: List<InstanceAdapter>,
    scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
) {

    private class Probed(val instance: RuntimeInstance, val atMs: Long)

    private class Flight {
        val result = CompletableDeferred<List<RuntimeInstance>>()
        var started = false
    }

    private val probed = MutableStateFlow<Map<String, Probed>>(emptyMap())
    private val flights = HashMap<String, Flight>()
    private val lock = Mutex()

    private val observed: Flow<List<RuntimeInstance>> =
        if (adapters.isEmpty()) {
            flowOf(emptyList<RuntimeInstance>())
        } else {
            combine(adapters.map { it.observe() }) { lists -> lists.flatMap { it } }
        }

    /**
     
     * Changing the order every time you refresh will cause users to click on the wrong row.
     */
    val instances: StateFlow<List<RuntimeInstance>> =
        observed
            .combine(probed) { base, overrides -> overlay(base, overrides) }
            .stateIn(scope, SharingStarted.Eagerly, emptyList<RuntimeInstance>())

    init {
        // Publish the merged view to two "unscoped" reading points: tool directory assembly (to filter out backends that cannot be installed)
        // With each round of environment prompts (to clarify which backend can be used at the moment). The registry is the only writing party.
        scope.launch {
            instances.collect { merged -> InstanceRuntimeSnapshot.publish(merged) }
        }
    }

    fun snapshot(): List<RuntimeInstance> = instances.value

    fun find(id: InstanceId): RuntimeInstance? = instances.value.firstOrNull { it.id == id }

    /** At this moment it is really possible to use instances ([RuntimeInstance.supports] already contains readiness judgment). */
    fun byCapability(capability: Capability): List<RuntimeInstance> =
        instances.value.filter { it.supports(capability) }

    fun ofKind(kind: InstanceKind): List<RuntimeInstance> =
        instances.value.filter { it.id.kind == kind }

    /**
     * Re-probe an instance. If it is within the TTL and is not [force], it will be returned to the cache directly without disturbing the backend.
     */
    suspend fun refresh(id: InstanceId, force: Boolean = false): RuntimeInstance? {
        val adapter = adapters.firstOrNull { it.kind == id.kind } ?: return null
        val cached = probed.value[id.serial]
        if (!force && ProbeTtl.isFresh(id.kind, cached?.atMs, clock())) {
            return cached?.instance ?: find(id)
        }
        val results = runSingleFlight(id.serial) { adapter.probe(id) }
        remember(results)
        return results.firstOrNull { it.id == id } ?: results.firstOrNull() ?: find(id)
    }

    /** Re-detect all instances of a backend (multiple SSH servers, multiple workspaces). */
    suspend fun refreshKind(kind: InstanceKind, force: Boolean = false): List<RuntimeInstance> {
        val adapter = adapters.firstOrNull { it.kind == kind } ?: return emptyList()
        val current = ofKind(kind)
        val now = clock()
        val fresh = current.isNotEmpty() && current.all {
            ProbeTtl.isFresh(kind, probed.value[it.id.serial]?.atMs, now)
        }
        if (!force && fresh) return current
        val results = runSingleFlight(adapter.kind.name) { adapter.probe(null) }
        remember(results)
        return results.ifEmpty { ofKind(kind) }
    }

    suspend fun invoke(id: InstanceId, actionId: String): ActionResult {
        val adapter = adapters.firstOrNull { it.kind == id.kind } ?: return ActionResult.Unsupported
        return adapter.invoke(id, actionId)
    }

    fun actions(id: InstanceId): List<InstanceAction> =
        adapters.firstOrNull { it.kind == id.kind }?.actions(id).orEmpty()

    fun backedToolNames(kind: InstanceKind): Set<String> =
        adapters.firstOrNull { it.kind == kind }?.backedToolNames().orEmpty()

    /**
     * Discard the probe cache. Pass null for all.
     *
     * At the same time, notify the adapter to recalculate `observe()`——binder died, Termux was installed/uninstalled, and the status in Room changed.
     * All fall under "cheap observations themselves expired".
     */
    fun invalidate(id: InstanceId? = null) {
        probed.update { current ->
            if (id == null) emptyMap() else current - id.serial
        }
        if (id == null) {
            adapters.forEach { it.invalidate() }
        } else {
            adapters.firstOrNull { it.kind == id.kind }?.invalidate()
        }
    }

    private fun remember(results: List<RuntimeInstance>) {
        if (results.isEmpty()) return
        val at = clock()
        probed.update { current ->
            current + results.associate { it.id.serial to Probed(it, at) }
        }
    }

    /**
     * Cache overrides observations, but only when cache **updates**: the backend's own observation stream is authoritative, probes are just supplementary
     * (For example, SSH's lastVerifiedAt is only known by probing).
     */
    private fun overlay(
        base: List<RuntimeInstance>,
        overrides: Map<String, Probed>,
    ): List<RuntimeInstance> {
        val merged = LinkedHashMap<String, RuntimeInstance>(base.size + overrides.size)
        base.forEach { merged[it.id.serial] = it }
        overrides.forEach { (serial, probed) ->
            val current = merged[serial]
            val currentAt = current?.lastProbeAt ?: 0L
            if (current == null || probed.atMs >= currentAt) {
                merged[serial] = probed.instance
            }
        }
        return merged.values.sortedWith(
            compareBy({ it.id.kind.ordinal }, { it.displayName }, { it.id.key }),
        )
    }

    private suspend fun runSingleFlight(
        key: String,
        block: suspend () -> List<RuntimeInstance>,
    ): List<RuntimeInstance> {
        val flight = lock.withLock { flights.getOrPut(key) { Flight() } }
        val owner = lock.withLock {
            if (flight.started) {
                false
            } else {
                flight.started = true
                true
            }
        }
        if (!owner) return awaitFlight(flight)

        return try {
            val value = block()
            flight.result.complete(value)
            value
        } catch (t: Throwable) {
            flight.result.completeExceptionally(t)
            throw t
        } finally {
            lock.withLock { if (flights[key] === flight) flights.remove(key) }
        }
    }

    /**
     * The result of the hitchhiker waiting for the first person. Give an empty list on first failure - the caller will fall back to the observation value of `observe()`,
     * This is better than raising the exception to the settings page (one probe failure should not crash the entire page).
     */
    private suspend fun awaitFlight(flight: Flight): List<RuntimeInstance> = try {
        flight.result.await()
    } catch (_: Throwable) {
        emptyList()
    }
}
