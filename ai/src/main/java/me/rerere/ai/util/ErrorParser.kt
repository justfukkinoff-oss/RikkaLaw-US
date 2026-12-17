package me.rerere.ai.util

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive

class HttpException(
    message: String,
    val statusCode: Int? = null,
) : RuntimeException(message)

fun JsonElement.parseErrorDetail(): HttpException {
    return when (this) {
        is JsonObject -> {
            // Try to get common error fields
            val errorFields = listOf("error", "detail", "message", "description")

            // Find the first existing error field
            val foundField = errorFields.firstOrNull { this[it] != null }

            if (foundField != null) {
                // Recursively parse found field values
                this[foundField]!!.parseErrorDetail()
            } else {
                // If no error fields are found, serialize the entire object
                HttpException(Json.encodeToString(JsonElement.serializer(), this))
            }
        }

        is JsonArray -> {
            if (this.isEmpty()) {
                HttpException("Unknown error: Empty JSON array")
            } else {
                // Recursively parse the first element of an array
                this.first().parseErrorDetail()
            }
        }

        is JsonPrimitive -> {
            // For primitive types, use its contents directly (covers JsonNull too — it's a JsonPrimitive subclass)
            HttpException(this.jsonPrimitive.content)
        }
    }
}
