package com.aura.mobile.core.domain.inference

import com.aura.mobile.core.domain.tool.ToolDefinition
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

@Serializable
data class ModelConfig(
    val id: String,
    val displayName: String,
    val filePath: String? = null,
    val expectedSha256: String? = null,
    val format: String = "builtin-heuristic",
    val maxContextTokens: Int = 4096,
    val temperature: Float = 0.2f
)

@Serializable
data class ModelCapabilities(
    val supportsStreaming: Boolean = true,
    val supportsToolCalling: Boolean = true,
    val maxContextTokens: Int = 4096,
    val runtimeName: String = "LocalHeuristic"
)

enum class ModelRuntimeState {
    UNLOADED,
    LOADING,
    READY,
    GENERATING,
    ERROR
}

data class InferenceMetrics(
    val coldStartMs: Long = 0L,
    val timeToFirstTokenMs: Long = 0L,
    val tokensPerSecond: Double = 0.0,
    val totalTokens: Int = 0
)

data class InferenceMessage(
    val role: String,
    val content: String,
    val imagePaths: List<String> = emptyList()
)

data class InferenceRequest(
    val systemPrompt: String,
    val messages: List<InferenceMessage>,
    val availableTools: List<ToolDefinition> = emptyList(),
    val maxOutputTokens: Int = 512,
    val temperature: Float = 0.2f
)

sealed class InferenceEvent {
    data object Started : InferenceEvent()
    data class Token(val text: String) : InferenceEvent()
    data class Completed(val fullText: String, val metrics: InferenceMetrics) : InferenceEvent()
    data class Error(val message: String, val recoverable: Boolean = true) : InferenceEvent()
    data object Cancelled : InferenceEvent()
}

/**
 * Model-independent inference abstraction. The agent runtime depends only on this
 * interface, never on a specific inference library (LiteRT-LM, llama.cpp, etc.).
 */
interface ModelProvider {
    val state: ModelRuntimeState
    val activeConfig: ModelConfig?

    suspend fun load(config: ModelConfig)
    fun unload()
    fun stream(request: InferenceRequest): Flow<InferenceEvent>
    suspend fun cancel()
    fun capabilities(): ModelCapabilities
}
