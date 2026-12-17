package me.rerere.rikkalaw.data.datastore.migration

import android.util.Log
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import me.rerere.rikkalaw.runtime.util.JsonInstant

private const val TAG = "SettingsJsonMigrator"

/**
 * Apply the same migration logic as DataStore migration to settings.json in the backup file.
 *
 * DataStore migration works on decentralized key-value storage, and the settings.json in the backup file
 * is the serialization result of the entire [me.rerere.rikkalaw.data.datastore.Settings] object.
 * This utility class is responsible for performing equivalent migration operations on old format JSON before deserialization.
 */
object SettingsJsonMigrator {

    /**
     * Apply all versions of migrations to the settings JSON string in sequence.
     * If an exception occurs, the original JSON is returned without interrupting the recovery process.
     */
    fun migrate(settingsJson: String): String {
        return runCatching {
            val root = JsonInstant.parseToJsonElement(settingsJson).jsonObject.toMutableMap()

            // V1: Fix the type field of fully qualified class name in mcpServers
            root["mcpServers"]?.let { element ->
                val migrated = migrateMcpServersJson(JsonInstant.encodeToString(element))
                root["mcpServers"] = JsonInstant.parseToJsonElement(migrated)
            }

            // V2: Fix the type field of UIMessagePart in assistants
            root["assistants"]?.let { element ->
                val migrated = migrateAssistantsJson(JsonInstant.encodeToString(element))
                root["assistants"] = JsonInstant.parseToJsonElement(migrated)
            }

            // V3: Extract embedded quickMessages in assistants as global quickMessages
            root["assistants"]?.let { element ->
                val (migratedAssistants, extractedQuickMessages) =
                    migrateAssistantsQuickMessages(JsonInstant.encodeToString(element))
                root["assistants"] = JsonInstant.parseToJsonElement(migratedAssistants)

                if (extractedQuickMessages.isNotEmpty()) {
                    val existing = root["quickMessages"]
                    val existingArray = existing?.let {
                        runCatching { JsonInstant.parseToJsonElement(JsonInstant.encodeToString(it)) as? JsonArray }.getOrNull()
                    } ?: JsonArray(emptyList())
                    val existingIds = existingArray.mapNotNull {
                        (it as? JsonObject)?.get("id")?.toString()?.trim('"')
                    }.toSet()
                    val merged = JsonArray(
                        existingArray + extractedQuickMessages.filter { e ->
                            val id = (e as? JsonObject)?.get("id")?.toString()?.trim('"')
                            id != null && id !in existingIds
                        }
                    )
                    root["quickMessages"] = merged
                }
            }

            // V4/V5: the previous migration encoded the old model-dependent default as 2k.
            // Remove only that legacy value. A missing/null field means the new 1%-of-context
            // default and must remain unset so it can adapt to the active model.
            if (root["contextCompactionTargetTokensK"]?.toString() == "2") {
                root["contextCompactionTargetTokensK"] = JsonNull
            }

            JsonInstant.encodeToString(JsonObject(root))
        }.onFailure {
            Log.e(TAG, "migrate: Failed to migrate settings JSON, using original", it)
        }.getOrDefault(settingsJson)
    }
}
