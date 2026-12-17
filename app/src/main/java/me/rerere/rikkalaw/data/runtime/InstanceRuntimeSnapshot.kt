package me.rerere.rikkalaw.data.runtime

/**
 * In-process "instance status at this moment" snapshot.
 *
 * Reason for existence: assembly of tool directories ([me.rerere.rikkalaw.data.ai.ToolSurfaceResolver]) and each round
 * Environment prompts (`AppEnvironmentTransformer`) are purely functional call points, without coroutine scope, and should not be used for
 * Read the status once and pass a registry in the signature. The registry publishes its merged view here, and the two reading points read it directly.
 *
 * This is consistent with the approach of `TermuxRuntime`: process-level `@Volatile` snapshot, unique to the writer (registry), read-only to the reader.
 * Default empty list - **Nothing is filtered when the registry is not up, and nothing is written into the prompt**. This is a safe default: I would rather give more tools,
 * Don't hide your abilities just because you don't have data.
 */
object InstanceRuntimeSnapshot {

    @Volatile
    private var snapshot: List<RuntimeInstance> = emptyList()

    val current: List<RuntimeInstance> get() = snapshot

    /** Should only be called by [InstanceRegistry]. */
    fun publish(instances: List<RuntimeInstance>) {
        snapshot = instances
    }

    /** For testing and "do over again" use: all read points return to default after clearing. */
    fun clear() {
        snapshot = emptyList()
    }

    fun ofKind(kind: InstanceKind): List<RuntimeInstance> = snapshot.filter { it.id.kind == kind }
}
