package me.rerere.rikkalaw.ui.hooks

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner

/**
 * Remembers the current Lifecycle.State of the application's LifecycleOwner
 * (usually the Activity or Fragment hosting the Compose UI).
 *
 * The returned State object will update whenever the lifecycle state changes
 * (e.g., from STARTED to RESUMED).
 *
 * @return A State object holding the current Lifecycle.State.
 */
@Composable
fun rememberAppLifecycleState(): State<Lifecycle.State> {
    // 1. Get the current LifecycleOwner.
    // LocalLifecycleOwner is a CompositionLocal that provides the LifecycleOwner of the current composition context.
    val lifecycleOwner: LifecycleOwner = LocalLifecycleOwner.current
    // 2. Use remember to create a MutableState to store the current life cycle state.
    // The initialization state is the current life cycle state.
    val lifecycleState = remember { mutableStateOf(lifecycleOwner.lifecycle.currentState) }
    // 3. Use DisposableEffect to add and remove a LifecycleObserver.
    // DisposableEffect is useful for scenarios where you need to perform side effects and cleanup operations when a Composable enters or leaves composition.
    // The key is set to lifecycleOwner.lifecycle to ensure that the effect is handled correctly when (rarely) the lifecycle object itself changes.
    DisposableEffect(lifecycleOwner.lifecycle) {
        // Create a LifecycleEventObserver.
        // When any life cycle event occurs, onStateChanged is called.
        val observer = LifecycleEventObserver { _, _ ->
            // After a lifecycle event occurs, update the value of lifecycleState to the current lifecycle state.
            // This triggers a reorganization using the lifecycleState's Composable.
            lifecycleState.value = lifecycleOwner.lifecycle.currentState
        }
        // Add observers to the lifecycle.
        lifecycleOwner.lifecycle.addObserver(observer)
        // The onDispose block is called when the Composable leaves the composition to clean up resources.
        onDispose {
            // Remove observers to prevent memory leaks.
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }
    // 4. Return the State object that stores the life cycle state.
    return lifecycleState
}
