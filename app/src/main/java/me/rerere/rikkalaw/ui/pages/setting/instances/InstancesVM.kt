package me.rerere.rikkalaw.ui.pages.setting.instances

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import me.rerere.rikkalaw.data.ai.tools.InstanceFilterMode
import me.rerere.rikkalaw.data.preferences.InstancePreferences
import me.rerere.rikkalaw.data.runtime.InstanceId
import me.rerere.rikkalaw.data.runtime.InstanceKind
import me.rerere.rikkalaw.data.runtime.InstanceRegistry
import me.rerere.rikkalaw.data.runtime.RuntimeInstance

/**
 * The status of the running instance page.
 *
 * Only do two things: hand over the merged view of [InstanceRegistry] to the UI and trigger it once when the user clicks "Redetect"
 * Forced detection. [busy] is the "probing instance key", used to put progress inline rather than full page spinner - SSH may take a few seconds.
 */
class InstancesVM(
    private val registry: InstanceRegistry,
    private val preferences: InstancePreferences,
) : ViewModel() {

    val instances: StateFlow<List<RuntimeInstance>> = registry.instances

    /** To what extent the tool directory is trimmed according to the instance status (setting item, default ABSENT_ONLY). */
    val filterMode: StateFlow<InstanceFilterMode> = preferences.filterMode

    fun setFilterMode(mode: InstanceFilterMode) {
        viewModelScope.launch { preferences.setFilterMode(mode) }
    }

    private val _busy = MutableStateFlow<Set<String>>(emptySet())
    val busy: StateFlow<Set<String>> = _busy.asStateFlow()

    fun refresh(id: InstanceId) {
        if (id.serial in _busy.value) return
        _busy.update { it + id.serial }
        viewModelScope.launch {
            try {
                registry.refresh(id, force = true)
            } finally {
                _busy.update { it - id.serial }
            }
        }
    }

    /**
     
     */
    fun refreshAll() {
        viewModelScope.launch {
            InstanceKind.entries
                .filter { it != InstanceKind.APP_HOST }
                .forEach { kind ->
                    val keys = registry.ofKind(kind).map { it.id.serial }
                    _busy.update { it + keys }
                    try {
                        registry.refreshKind(kind, force = true)
                    } finally {
                        _busy.update { it - keys.toSet() }
                    }
                }
        }
    }

    fun runAction(id: InstanceId, actionId: String) {
        viewModelScope.launch { registry.invoke(id, actionId) }
    }
}
