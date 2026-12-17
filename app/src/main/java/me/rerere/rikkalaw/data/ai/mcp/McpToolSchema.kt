package me.rerere.rikkalaw.data.ai.mcp

import io.modelcontextprotocol.kotlin.sdk.types.ToolSchema
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import me.rerere.ai.core.InputSchema

private const val REF = "\$ref"

/**
 * Convert MCP tool inputSchema to internal [InputSchema].
 *
 * [InputSchema.Obj] does not carry `$defs`, and some providers (such as Gemini) do not accept `$ref`.
 * Therefore, the in-document references (`#/...`) are expanded inline here to avoid issuing dangling references and causing the entire request to be rejected.
 */
internal fun ToolSchema.toSchema(): InputSchema {
    val properties = properties ?: JsonObject(emptyMap())
    val root = JsonObject(buildMap {
        put("type", type ?: JsonPrimitive("object"))
        put("properties", properties)
        defs?.let { put("\$defs", it) }
    })
    return InputSchema.Obj(
        properties = inlineSchemaMap(properties, root, emptySet()),
        required = required,
    )
}

// Key whose value is a sub-Schema (or array of sub-Schemas)
private val SCHEMA_KEYWORDS = setOf(
    "items", "prefixItems", "additionalItems", "unevaluatedItems", "contains",
    "additionalProperties", "unevaluatedProperties", "propertyNames",
    "allOf", "anyOf", "oneOf", "not", "if", "then", "else", "contentSchema",
)

// The value is the keyword of the "Name -> Child Schema" mapping
private val SCHEMA_MAP_KEYWORDS = setOf(
    "properties", "patternProperties", "dependentSchemas", "\$defs", "definitions",
)

private fun inlineSchemaMap(schemas: JsonObject, root: JsonObject, resolving: Set<String>): JsonObject =
    JsonObject(schemas.mapValues { inlineSchema(it.value, root, resolving) })

/**
 * Only traverse downward along the keywords carrying the sub-Schema; `enum`, `const`, `default`, `examples` and other literal data
 * Leave the field unchanged even if it contains `$ref`.
 */
private fun inlineSchema(schema: JsonElement, root: JsonObject, resolving: Set<String>): JsonElement {
    if (schema !is JsonObject) return schema
    val ref = (schema[REF] as? JsonPrimitive)?.takeIf { it.isString }?.content
    val inlined = (if (ref != null) schema - REF else schema).mapValues { (key, value) ->
        when {
            key in SCHEMA_KEYWORDS && value is JsonArray ->
                JsonArray(value.map { inlineSchema(it, root, resolving) })

            key in SCHEMA_KEYWORDS -> inlineSchema(value, root, resolving)
            key in SCHEMA_MAP_KEYWORDS && value is JsonObject -> inlineSchemaMap(value, root, resolving)
            else -> value
        }
    }
    if (ref == null) return JsonObject(inlined)

    val target = root.resolvePointer(ref) as? JsonObject
    val expanded = when {
        // Unresolved references (external URL, pointer does not exist) fall back to unrestricted types
        target == null -> emptyMap()
        // The circular reference cannot be fully expanded, and only the type is retained when returning to itself.
        ref in resolving -> target.filterKeys { it == "type" }
        else -> inlineSchema(target, root, resolving + ref) as JsonObject
    }
    // Keywords at the same level as $ref (description, default, etc.) override the referenced definition
    return JsonObject(expanded + inlined)
}

/** Parse the JSON Pointer reference in the document (such as `#/$defs/Foo`), and return null if not found. */
private fun JsonObject.resolvePointer(ref: String): JsonElement? {
    if (!ref.startsWith("#")) return null
    val tokens = ref.removePrefix("#").split("/").drop(1)
        .map { it.replace("~1", "/").replace("~0", "~") }
    return tokens.fold<String, JsonElement?>(this) { current, token ->
        when (current) {
            is JsonObject -> current[token]
            is JsonArray -> token.toIntOrNull()?.let(current::getOrNull)
            else -> null
        }
    }
}
