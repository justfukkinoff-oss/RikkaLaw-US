package me.rerere.rikkalaw.di

import android.content.Context
import me.rerere.rikkalaw.AppScope
import me.rerere.rikkalaw.data.runtime.AppHostInstanceAdapter
import me.rerere.rikkalaw.data.runtime.InstanceRegistry
import me.rerere.rikkalaw.data.runtime.ShizukuInstanceAdapter
import me.rerere.rikkalaw.data.runtime.SshInstanceAdapter
import me.rerere.rikkalaw.data.runtime.TermuxInstanceAdapter
import me.rerere.rikkalaw.data.runtime.WorkspaceInstanceAdapter
import org.koin.dsl.module

/**
 * Run the assembly of the instance.
 *
 * The registry uses `AppScope` (process level) instead of page scope: instance status belongs to the entire application, headless path
 * (Telegram / cron / workflow / subagent) must read the same copy, otherwise "UI green, scheduled task red" will appear.
 */
val runtimeModule = module {
    single { AppHostInstanceAdapter(get<Context>()) }
    single { ShizukuInstanceAdapter(get<Context>()) }
    single { WorkspaceInstanceAdapter(get(), get()) }
    single { SshInstanceAdapter(get<Context>(), get()) }
    single { TermuxInstanceAdapter(get<Context>()) }
    // Instance's own preferences (currently only directory cropping gear). Constructs synchronously seed runtime values.
    single { me.rerere.rikkalaw.data.preferences.InstancePreferences(get<Context>()) }

    single {
        InstanceRegistry(
            adapters = listOf(
                get<AppHostInstanceAdapter>(),
                get<ShizukuInstanceAdapter>(),
                get<WorkspaceInstanceAdapter>(),
                get<SshInstanceAdapter>(),
                get<TermuxInstanceAdapter>(),
            ),
            scope = get<AppScope>(),
        )
    }
}
