package com.aura.mobile.inference

import android.content.Context
import com.aura.mobile.core.domain.inference.InferenceEvent
import com.aura.mobile.core.domain.inference.InferenceMetrics
import com.aura.mobile.core.domain.inference.InferenceRequest
import com.aura.mobile.core.domain.inference.ModelCapabilities
import com.aura.mobile.core.domain.inference.ModelConfig
import com.aura.mobile.core.domain.inference.ModelProvider
import com.aura.mobile.core.domain.inference.ModelRuntimeState
import com.google.mediapipe.tasks.genai.llminference.LlmInference
import com.google.mediapipe.tasks.genai.llminference.ProgressListener
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * On-device Gemma / MediaPipe GenAI provider supporting `.task` and `.bin`
 * quantized model files imported by the user into app storage.
 */
class MediaPipeGemmaProvider(
    private val context: Context
) : ModelProvider {

    @Volatile
    override var state: ModelRuntimeState = ModelRuntimeState.UNLOADED
        private set

    @Volatile
    override var activeConfig: ModelConfig? = null
        private set

    private var llmInference: LlmInference? = null
    private var coldStartMs: Long = 0L
    private val cancelled = AtomicBoolean(false)
    private val inferenceMutex = Mutex()

    override suspend fun load(config: ModelConfig) = withContext(Dispatchers.IO) {
        inferenceMutex.withLock {
            val path = config.filePath
                ?: throw IllegalArgumentException("ModelConfig.filePath is required for MediaPipeGemmaProvider.")
            val file = File(path)
            if (!file.exists()) {
                state = ModelRuntimeState.ERROR
                throw IllegalStateException("Model file not found at $path")
            }

            unload()
            state = ModelRuntimeState.LOADING
            val startMs = System.currentTimeMillis()
            try {
                val options = LlmInference.LlmInferenceOptions.builder()
                    .setModelPath(path)
                    .setMaxTokens(config.maxContextTokens.coerceAtMost(2048))
                    .build()

                llmInference = LlmInference.createFromOptions(context.applicationContext, options)
                coldStartMs = System.currentTimeMillis() - startMs
                activeConfig = config
                state = ModelRuntimeState.READY
            } catch (e: Exception) {
                state = ModelRuntimeState.ERROR
                llmInference = null
                activeConfig = null
                throw e
            }
        }
    }

    override fun unload() {
        cancelled.set(true)
        runCatching { llmInference?.close() }
        llmInference = null
        activeConfig = null
        state = ModelRuntimeState.UNLOADED
    }

    override suspend fun cancel() {
        cancelled.set(true)
        if (state == ModelRuntimeState.GENERATING) {
            state = ModelRuntimeState.READY
        }
    }

    override fun capabilities(): ModelCapabilities = ModelCapabilities(
        supportsStreaming = true,
        supportsToolCalling = true,
        maxContextTokens = activeConfig?.maxContextTokens ?: 2048,
        runtimeName = "MediaPipe-GenAI-Gemma"
    )

    override fun stream(request: InferenceRequest): Flow<InferenceEvent> = callbackFlow {
        inferenceMutex.lock()
        val engine = llmInference
        if (engine == null) {
            inferenceMutex.unlock()
            trySend(InferenceEvent.Error("No Gemma model is loaded.", recoverable = true))
            close()
            return@callbackFlow
        }

        cancelled.set(false)
        state = ModelRuntimeState.GENERATING
        trySend(InferenceEvent.Started)

        val prompt = formatGemmaPrompt(request)
        val startMs = System.currentTimeMillis()
        var firstTokenMs = 0L
        var tokenCount = 0
        val fullText = StringBuilder()

        try {
            val listener = ProgressListener<String> { partialResult, done ->
                if (cancelled.get()) {
                    if (done) {
                        state = ModelRuntimeState.READY
                        trySend(InferenceEvent.Cancelled)
                        close()
                    }
                    return@ProgressListener
                }

                if (!partialResult.isNullOrEmpty()) {
                    if (tokenCount == 0) {
                        firstTokenMs = System.currentTimeMillis() - startMs
                    }
                    tokenCount++
                    fullText.append(partialResult)
                    trySend(InferenceEvent.Token(partialResult))
                }

                if (done) {
                    val elapsedSec = ((System.currentTimeMillis() - startMs).coerceAtLeast(1L)) / 1000.0
                    state = ModelRuntimeState.READY
                    trySend(
                        InferenceEvent.Completed(
                            fullText = fullText.toString(),
                            metrics = InferenceMetrics(
                                coldStartMs = coldStartMs,
                                timeToFirstTokenMs = firstTokenMs,
                                tokensPerSecond = tokenCount / elapsedSec,
                                totalTokens = tokenCount
                            )
                        )
                    )
                    close()
                }
            }

            // Re-create or invoke async generation with per-call progress listener via session-less API
            val future = engine.generateResponseAsync(prompt, listener)
            awaitClose {
                if (!future.isDone) {
                    cancelled.set(true)
                    future.cancel(true)
                }
                if (state == ModelRuntimeState.GENERATING) {
                    state = ModelRuntimeState.READY
                }
                if (inferenceMutex.isLocked) {
                    inferenceMutex.unlock()
                }
            }
        } catch (e: Exception) {
            state = ModelRuntimeState.ERROR
            if (inferenceMutex.isLocked) {
                inferenceMutex.unlock()
            }
            trySend(InferenceEvent.Error(e.message ?: "Gemma inference failed"))
            close()
        }
    }.flowOn(Dispatchers.IO)

    private fun formatGemmaPrompt(request: InferenceRequest): String = buildString {
        val webEnabled = request.availableTools.any { it.name == "web.search" }
        append("<start_of_turn>user\n")
        appendLine("You are AURA (Autonomous User-centric Runtime Assistant), a private Android AI assistant running locally on the user's phone.")
        appendLine("Your built-in abilities:")
        appendLine("1. Chat and answer questions.")
        appendLine("2. Notes: create, search, and delete local notes.")
        appendLine("3. Reminders: schedule, list, and complete reminders with notifications.")
        appendLine("4. Documents: search and summarize user-selected local files.")
        appendLine("5. Apps & Maps: list installed apps, launch any app, open URLs, or search Maps.")
        appendLine("6. Screen UI Bridge (when enabled): inspect active screen elements and coordinates.")
        if (webEnabled) {
            appendLine("7. Live Web Search (ONLINE ENABLED): You HAVE live internet access right now via web.search(query) and web.fetch(url). For ANY real-time info (stock prices, weather, news, today's data), ALWAYS call CALL_TOOL: web.search {\"query\":\"...\"} instead of saying you lack real-time data.")
        }
        appendLine()
        appendLine("Rules:")
        appendLine("- For conversation or questions about yourself/capabilities, answer directly in friendly plain text.")
        appendLine("- ONLY when the user asks you to perform an action, output ONE line starting with CALL_TOOL:")
        appendLine("""  CALL_TOOL: apps.launch {"app":"YouTube"}""")
        appendLine("""  CALL_TOOL: notes.create {"title":"Title","body":"Body"}""")
        appendLine("""  CALL_TOOL: reminders.create {"title":"Call Mom","due_at":"in 10 minutes"}""")
        appendLine("""  CALL_TOOL: reminders.list {}""")
        appendLine("""  CALL_TOOL: notes.search {"query":"keyword"}""")
        appendLine("""  CALL_TOOL: files.list_selected {}""")
        appendLine("""  CALL_TOOL: screen.read_hierarchy {}""")
        appendLine("""  CALL_TOOL: web.search {"query":"latest news"}""")
        appendLine("- Never output raw JSON unless it is after CALL_TOOL:.")
        if (request.systemPrompt.isNotBlank()) {
            appendLine()
            appendLine(request.systemPrompt)
        }
        if (request.availableTools.isNotEmpty()) {
            appendLine()
            appendLine("All registered tools:")
            request.availableTools.forEach { tool ->
                val args = tool.inputSchema.properties.keys.joinToString(", ")
                appendLine("- ${tool.name}($args)")
            }
        }
        appendLine()
        request.messages.forEach { msg ->
            appendLine("${msg.role.uppercase()}: ${msg.content}")
        }
        append("<end_of_turn>\n<start_of_turn>model\n")
    }
}
