package com.aura.mobile.inference

import com.aura.mobile.core.domain.inference.InferenceEvent
import com.aura.mobile.core.domain.inference.InferenceRequest
import com.aura.mobile.core.domain.inference.LocalHeuristicModelProvider
import com.aura.mobile.core.domain.inference.ModelCapabilities
import com.aura.mobile.core.domain.inference.ModelConfig
import com.aura.mobile.core.domain.inference.ModelProvider
import com.aura.mobile.core.domain.inference.ModelRuntimeState
import kotlinx.coroutines.flow.Flow

/**
 * Routes inference requests to:
 * - LocalHeuristicModelProvider (built-in offline)
 * - LiteRtLmModelProvider (.litertlm models like Gemma 4 E2B)
 * - MediaPipeGemmaProvider (.task / .bin models like Gemma 3 1B)
 */
class SwitchableModelProvider(
    private val builtinProvider: LocalHeuristicModelProvider,
    private val gemmaProvider: MediaPipeGemmaProvider,
    private val liteRtLmProvider: LiteRtLmModelProvider
) : ModelProvider {

    @Volatile
    private var activeProvider: ModelProvider = builtinProvider

    override val state: ModelRuntimeState
        get() = activeProvider.state

    override val activeConfig: ModelConfig?
        get() = activeProvider.activeConfig

    override suspend fun load(config: ModelConfig) {
        val path = config.filePath
        when {
            path.isNullOrBlank() -> {
                gemmaProvider.unload()
                liteRtLmProvider.unload()
                activeProvider = builtinProvider
                builtinProvider.load(config)
            }
            path.endsWith(".litertlm", ignoreCase = true) -> {
                builtinProvider.unload()
                gemmaProvider.unload()
                liteRtLmProvider.load(config)
                activeProvider = liteRtLmProvider
            }
            else -> {
                builtinProvider.unload()
                liteRtLmProvider.unload()
                gemmaProvider.load(config)
                activeProvider = gemmaProvider
            }
        }
    }

    override fun unload() {
        activeProvider.unload()
        activeProvider = builtinProvider
    }

    override fun stream(request: InferenceRequest): Flow<InferenceEvent> =
        activeProvider.stream(request)

    override suspend fun cancel() {
        activeProvider.cancel()
    }

    override fun capabilities(): ModelCapabilities =
        activeProvider.capabilities()
}
