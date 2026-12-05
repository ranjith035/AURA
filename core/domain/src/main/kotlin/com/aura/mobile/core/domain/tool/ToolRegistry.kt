package com.aura.mobile.core.domain.tool

import com.aura.mobile.core.domain.model.ToolResult
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import java.util.concurrent.ConcurrentHashMap

/**
 * Central registry for local tools. Handles schema validation, timeout enforcement,
 * and idempotency key deduplication so retried background tasks never duplicate writes.
 */
class ToolRegistry(
    private val json: Json = Json { ignoreUnknownKeys = false }
) {
    private val tools = ConcurrentHashMap<String, AuraTool>()
    private val idempotencyCache = ConcurrentHashMap<String, ToolResult>()

    fun register(tool: AuraTool) {
        tools[tool.definition.name] = tool
    }

    fun registerAll(vararg items: AuraTool) {
        items.forEach { register(it) }
    }

    fun get(name: String): AuraTool? = tools[name]

    fun listDefinitions(): List<ToolDefinition> =
        tools.values.map { it.definition }.sortedBy { it.name }

    fun validate(toolName: String, argumentsJson: String): Pair<ToolDefinition?, ValidationResult> {
        val tool = tools[toolName]
            ?: return null to ValidationResult.Invalid(listOf("Unknown tool '$toolName'."))
        return tool.definition to ToolSchemaValidator.validate(tool.definition.inputSchema, argumentsJson, json)
    }

    suspend fun execute(
        toolName: String,
        argumentsJson: String,
        context: ToolExecutionContext
    ): ToolResult {
        val tool = tools[toolName]
            ?: return ToolResult(
                success = false,
                errorCode = "UNKNOWN_TOOL",
                userMessage = "Tool '$toolName' is not registered."
            )

        if (tool.definition.supportsIdempotency) {
            idempotencyCache[context.idempotencyKey]?.let { cached ->
                return cached
            }
        }

        val validation = ToolSchemaValidator.validate(tool.definition.inputSchema, argumentsJson, json)
        if (validation is ValidationResult.Invalid) {
            return ToolResult(
                success = false,
                errorCode = "INVALID_ARGUMENTS",
                userMessage = "Invalid tool arguments: ${validation.errors.joinToString("; ")}"
            )
        }

        val parsed = (validation as ValidationResult.Valid).parsedArguments
        return try {
            val result = withTimeout(tool.definition.timeoutMs) {
                tool.execute(parsed, context)
            }
            if (tool.definition.supportsIdempotency && result.success) {
                idempotencyCache[context.idempotencyKey] = result
            }
            result
        } catch (_: TimeoutCancellationException) {
            ToolResult(
                success = false,
                errorCode = "TOOL_TIMEOUT",
                userMessage = "Tool '$toolName' timed out after ${tool.definition.timeoutMs} ms."
            )
        } catch (e: Exception) {
            ToolResult(
                success = false,
                errorCode = "TOOL_ERROR",
                userMessage = "Tool '$toolName' failed: ${e.message ?: "Unknown error"}"
            )
        }
    }

    fun clearIdempotencyCache() {
        idempotencyCache.clear()
    }
}
