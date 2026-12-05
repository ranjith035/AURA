package com.aura.mobile.inference

import android.content.Context
import com.aura.mobile.core.domain.inference.InferenceEvent
import com.aura.mobile.core.domain.inference.InferenceMetrics
import com.aura.mobile.core.domain.inference.InferenceRequest
import com.aura.mobile.core.domain.inference.ModelCapabilities
import com.aura.mobile.core.domain.inference.ModelConfig
import com.aura.mobile.core.domain.inference.ModelProvider
import com.aura.mobile.core.domain.inference.ModelRuntimeState
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.LogSeverity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * On-device LiteRT-LM provider supporting `.litertlm` quantized model files
 * (such as Gemma 4 E2B, Gemma 3, Qwen, or Phi).
 */
class LiteRtLmModelProvider(
    private val context: Context
) : ModelProvider {

    @Volatile
    override var state: ModelRuntimeState = ModelRuntimeState.UNLOADED
        private set

    @Volatile
    override var activeConfig: ModelConfig? = null
        private set

    private var engine: Engine? = null
    private var coldStartMs: Long = 0L
    private val cancelled = AtomicBoolean(false)
    private val mutex = Mutex()

    override suspend fun load(config: ModelConfig) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val path = config.filePath
                ?: throw IllegalArgumentException("ModelConfig.filePath is required for LiteRtLmModelProvider.")
            val file = File(path)
            if (!file.exists()) {
                state = ModelRuntimeState.ERROR
                throw IllegalStateException("Model file not found at $path")
            }

            unload()
            state = ModelRuntimeState.LOADING
            val startMs = System.currentTimeMillis()
            try {
                runCatching { Engine.setNativeMinLogSeverity(LogSeverity.ERROR) }
                val backend = if (path.contains("gpu", ignoreCase = true)) {
                    Backend.GPU()
                } else {
                    Backend.CPU()
                }
                val created = createEngineWithVisionFallback(path, backend)
                engine = created
                coldStartMs = System.currentTimeMillis() - startMs
                activeConfig = config
                state = ModelRuntimeState.READY
            } catch (e: Exception) {
                state = ModelRuntimeState.ERROR
                engine = null
                activeConfig = null
                throw e
            }
        }
    }

    private fun createEngineWithVisionFallback(path: String, textBackend: Backend): Engine {
        val candidates = listOf(
            EngineConfig(
                modelPath = path,
                backend = textBackend,
                visionBackend = Backend.GPU(),
                cacheDir = context.cacheDir.absolutePath
            ),
            EngineConfig(
                modelPath = path,
                backend = textBackend,
                visionBackend = Backend.CPU(),
                cacheDir = context.cacheDir.absolutePath
            ),
            EngineConfig(
                modelPath = path,
                backend = textBackend,
                cacheDir = context.cacheDir.absolutePath
            )
        )
        var lastError: Exception? = null
        for (cfg in candidates) {
            try {
                return Engine(cfg).apply { initialize() }
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw lastError ?: IllegalStateException("Failed to initialize LiteRT-LM engine.")
    }

    override fun unload() {
        cancelled.set(true)
        runCatching { engine?.close() }
        engine = null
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
        maxContextTokens = activeConfig?.maxContextTokens ?: 4096,
        runtimeName = "LiteRT-LM"
    )

    override fun stream(request: InferenceRequest): Flow<InferenceEvent> = flow {
        mutex.withLock {
            val activeEngine = engine
            if (activeEngine == null) {
                emit(InferenceEvent.Error("No LiteRT-LM model is loaded.", recoverable = true))
                return@flow
            }

            cancelled.set(false)
            state = ModelRuntimeState.GENERATING
            emit(InferenceEvent.Started)

            val prompt = formatPrompt(request)
            val imagePaths = request.messages.flatMap { it.imagePaths }.distinct().filter { File(it).exists() }
            val startMs = System.currentTimeMillis()
            var firstTokenMs = 0L
            var tokenCount = 0
            val fullText = StringBuilder()

            try {
                activeEngine.createConversation().use { conversation ->
                    val streamFlow = if (imagePaths.isNotEmpty()) {
                        val userQuestion = request.messages.lastOrNull { it.role == "user" }?.content
                            ?: "Describe this image in detail."
                        val visionPrompt = buildString {
                            appendLine("Analyze the attached image carefully and fulfill the user's request directly using all visible text, dates, names, and details from the image.")
                            if (request.systemPrompt.contains("Custom User Instructions:")) {
                                val custom = request.systemPrompt.substringAfter("Custom User Instructions:").substringBefore("Relevant local memories:").trim()
                                if (custom.isNotBlank()) {
                                    appendLine()
                                    appendLine(custom)
                                }
                            }
                            appendLine()
                            append("User request: ")
                            append(userQuestion)
                        }
                        val parts = buildList {
                            imagePaths.forEach { add(Content.ImageFile(it)) }
                            add(Content.Text(visionPrompt))
                        }
                        conversation.sendMessageAsync(Contents.of(*parts.toTypedArray()))
                    } else {
                        conversation.sendMessageAsync(prompt)
                    }
                    streamFlow.collect { chunk ->
                        if (cancelled.get()) {
                            throw CancellationException("Generation cancelled by user")
                        }
                        val piece = chunk.toString()
                        if (piece.isNotEmpty()) {
                            if (tokenCount == 0) {
                                firstTokenMs = System.currentTimeMillis() - startMs
                            }
                            tokenCount++
                            fullText.append(piece)
                            emit(InferenceEvent.Token(piece))
                        }
                    }
                }

                val elapsedSec = ((System.currentTimeMillis() - startMs).coerceAtLeast(1L)) / 1000.0
                state = ModelRuntimeState.READY
                emit(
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
            } catch (_: CancellationException) {
                state = ModelRuntimeState.READY
                emit(InferenceEvent.Cancelled)
            } catch (e: Exception) {
                state = ModelRuntimeState.ERROR
                emit(InferenceEvent.Error(e.message ?: "LiteRT-LM inference failed"))
            }
        }
    }.flowOn(Dispatchers.IO)

    private fun formatPrompt(request: InferenceRequest): String = buildString {
        val webEnabled = request.availableTools.any { it.name == "web.search" }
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
    }
}
