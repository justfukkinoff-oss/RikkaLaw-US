package me.rerere.rikkalaw.data.preferences

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import me.rerere.rikkalaw.data.ai.tools.InstanceFilterMode
import me.rerere.rikkalaw.data.ai.tools.InstanceToolFilter
import me.rerere.rikkalaw.data.ai.tools.InstanceFilterRuntime

private val Context.instanceDataStore by preferencesDataStore(name = "instance_prefs")

/**
 * There is only one knob for running the instance's own preference: how far the tool directory should be reduced according to the instance status.
 *
 * Use a separate DataStore instead of inserting `Settings`: This table only serves this function, inserting it into Settings will affect
 * Backup formats, migrations, and 1,200-line mapping paragraphs are nothing to gain.
 *
 * When constructing **Synchronous seeding** [InstanceFilterRuntime] (consistent with TermuxPreferences' approach):
 * The tool directory is assembled at a non-suspended call point, and it will be too late when the asynchronous stream is emitted - that round will be based on the compile-time default value.
 */
class InstancePreferences(private val context: Context) {

    private val store = context.instanceDataStore
    private val filterModeKey = stringPreferencesKey("filter_mode")

    private val _filterMode = MutableStateFlow(loadInitial())
    val filterMode: StateFlow<InstanceFilterMode> = _filterMode.asStateFlow()

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    init {
        scope.launch {
            store.data
                .map { prefs -> parse(prefs[filterModeKey]) }
                .distinctUntilChanged()
                .collect { mode ->
                    InstanceFilterRuntime.mode = mode
                    _filterMode.value = mode
                }
        }
    }

    suspend fun setFilterMode(mode: InstanceFilterMode) {
        store.edit { it[filterModeKey] = mode.name }
        InstanceFilterRuntime.mode = mode
        _filterMode.value = mode
    }

    private fun loadInitial(): InstanceFilterMode {
        val stored = runBlocking { runCatching { store.data.first()[filterModeKey] }.getOrNull() }
        val mode = parse(stored)
        InstanceFilterRuntime.mode = mode
        return mode
    }

    /** What is saved is the enumeration name; if you read something you don’t recognize (downgrade installation, manual modification of files), it will return to the default file instead of crashing. */
    private fun parse(raw: String?): InstanceFilterMode =
        raw?.let { name -> runCatching { InstanceFilterMode.valueOf(name) }.getOrNull() }
            ?: InstanceToolFilter.DEFAULT_MODE
}
