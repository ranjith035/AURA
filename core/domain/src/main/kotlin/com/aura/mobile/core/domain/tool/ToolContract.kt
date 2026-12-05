package com.aura.mobile.core.domain.tool

import com.aura.mobile.core.domain.model.ToolResult
import com.aura.mobile.core.domain.security.Capability
import com.aura.mobile.core.domain.security.RiskTier
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull

@Serializable
enum class JsonFieldType {
    STRING,
    INTEGER,
    NUMBER,
    BOOLEAN,
    ARRAY,
    OBJECT
}

@Serializable
data class ToolSchemaProperty(
    val type: JsonFieldType,
    val description: String,
    val format: String? = null
)

@Serializable
data class ToolInputSchema(
    val required: List<String> = emptyList(),
    val properties: Map<String, ToolSchemaProperty> = emptyMap()
)

@Serializable
data class ToolDefinition(
    val name: String,
    val version: String = "1.0",
    val description: String,
    val inputSchema: ToolInputSchema,
    val requiredCapabilities: List<Capability>,
    val riskTier: RiskTier,
    val timeoutMs: Long = 10_000L,
    val supportsIdempotency: Boolean = true
)

data class ToolExecutionContext(
    val taskId: String,
    val stepIndex: Int,
    val idempotencyKey: String
)

sealed class ValidationResult {
    data class Valid(val parsedArguments: JsonObject) : ValidationResult()
    data class Invalid(val errors: List<String>) : ValidationResult()
}

interface AuraTool {
    val definition: ToolDefinition
    suspend fun execute(arguments: JsonObject, context: ToolExecutionContext): ToolResult
}

object ToolSchemaValidator {

    fun validate(schema: ToolInputSchema, rawJson: String, json: kotlinx.serialization.json.Json): ValidationResult {
        val element: JsonElement = try {
            json.parseToJsonElement(rawJson)
        } catch (e: Exception) {
            return ValidationResult.Invalid(listOf("Malformed JSON arguments: ${e.message}"))
        }

        if (element !is JsonObject) {
            return ValidationResult.Invalid(listOf("Tool arguments must be a JSON object."))
        }

        val errors = mutableListOf<String>()

        for (req in schema.required) {
            val value = element[req]
            if (value == null) {
                errors.add("Missing required field '$req'.")
            } else if (value is JsonPrimitive && value.isString && value.content.isBlank()) {
                errors.add("Required field '$req' must not be blank.")
            }
        }

        for ((key, value) in element) {
            val prop = schema.properties[key]
            if (prop == null) {
                errors.add("Unexpected argument '$key'.")
                continue
            }
            if (!matchesType(value, prop.type)) {
                errors.add("Field '$key' expected type ${prop.type.name.lowercase()}.")
            }
        }

        return if (errors.isEmpty()) {
            ValidationResult.Valid(element)
        } else {
            ValidationResult.Invalid(errors)
        }
    }

    private fun matchesType(value: JsonElement, expected: JsonFieldType): Boolean = when (expected) {
        JsonFieldType.STRING -> value is JsonPrimitive && value.isString
        JsonFieldType.INTEGER -> value is JsonPrimitive && !value.isString && value.content.toLongOrNull() != null
        JsonFieldType.NUMBER -> value is JsonPrimitive && !value.isString && value.doubleOrNull != null
        JsonFieldType.BOOLEAN -> value is JsonPrimitive && !value.isString && value.booleanOrNull != null
        JsonFieldType.ARRAY -> value is kotlinx.serialization.json.JsonArray
        JsonFieldType.OBJECT -> value is JsonObject
    }
}
