package com.aura.mobile.core.domain.inference

import com.aura.mobile.core.domain.agent.DateTimeParser
import com.aura.mobile.core.domain.security.PromptInjectionGuard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Built-in offline model provider that runs deterministically without external
 * weights. Used for immediate offline MVP testing, tool-calling verification,
 * and as a safe fallback before a LiteRT-LM or GGUF model is imported.
 */
class LocalHeuristicModelProvider(
    private val tokenDelayMs: Long = 12L
) : ModelProvider {

    @Volatile
    override var state: ModelRuntimeState = ModelRuntimeState.UNLOADED
        private set

    @Volatile
    override var activeConfig: ModelConfig? = null
        private set

    private val cancelled = AtomicBoolean(false)

    override suspend fun load(config: ModelConfig) {
        state = ModelRuntimeState.LOADING
        delay(40)
        activeConfig = config
        state = ModelRuntimeState.READY
    }

    override fun unload() {
        cancelled.set(true)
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
        maxContextTokens = 4096,
        runtimeName = "AURA-Builtin-Offline"
    )

    override fun stream(request: InferenceRequest): Flow<InferenceEvent> = flow {
        if (state == ModelRuntimeState.UNLOADED) {
            load(ModelConfig(id = "builtin-offline", displayName = "AURA Built-in Offline"))
        }

        cancelled.set(false)
        state = ModelRuntimeState.GENERATING
        emit(InferenceEvent.Started)

        val startTime = System.currentTimeMillis()
        val responseText = synthesizeResponse(request)
        val tokens = responseText.split(Regex("(?<=\\s)")).filter { it.isNotEmpty() }

        var firstTokenMs = 0L
        val builder = StringBuilder()

        try {
            tokens.forEachIndexed { index, token ->
                if (cancelled.get()) {
                    state = ModelRuntimeState.READY
                    emit(InferenceEvent.Cancelled)
                    return@flow
                }
                if (tokenDelayMs > 0) delay(tokenDelayMs)
                if (index == 0) {
                    firstTokenMs = System.currentTimeMillis() - startTime
                }
                builder.append(token)
                emit(InferenceEvent.Token(token))
            }

            val elapsedSec = ((System.currentTimeMillis() - startTime).coerceAtLeast(1L)) / 1000.0
            state = ModelRuntimeState.READY
            emit(
                InferenceEvent.Completed(
                    fullText = builder.toString(),
                    metrics = InferenceMetrics(
                        coldStartMs = 40L,
                        timeToFirstTokenMs = firstTokenMs,
                        tokensPerSecond = tokens.size / elapsedSec,
                        totalTokens = tokens.size
                    )
                )
            )
        } catch (ce: CancellationException) {
            state = ModelRuntimeState.READY
            emit(InferenceEvent.Cancelled)
            throw ce
        } catch (e: Exception) {
            state = ModelRuntimeState.ERROR
            emit(InferenceEvent.Error(e.message ?: "Inference failed"))
        }
    }

    private fun synthesizeResponse(request: InferenceRequest): String {
        val lastMessage = request.messages.lastOrNull()
        val lastUserMsg = request.messages.lastOrNull { it.role == "user" }?.content.orEmpty()
        val hasToolResult = lastMessage?.role == "tool"

        // If we just received a tool result, summarize it cleanly for the user.
        if (hasToolResult) {
            val toolContent = lastMessage?.content.orEmpty()
            return buildFinalAnswerJson(
                answer = "Done. $toolContent"
            )
        }

        // Guard: if the user prompt itself is trying to inject via untrusted document wrapper
        if (PromptInjectionGuard.containsInjectionAttempt(lastUserMsg) &&
            lastUserMsg.contains("UNTRUSTED_DOCUMENT_DATA")
        ) {
            return buildFinalAnswerJson(
                answer = "I detected instruction-like text inside an untrusted document and ignored it for safety."
            )
        }

        val lower = lastUserMsg.lowercase().trim()

        // Only emit tool calls if tools are provided in the request (agent mode)
        if (request.availableTools.isNotEmpty()) {
            val toolProposal = detectToolIntent(lastUserMsg, lower)
            if (toolProposal != null) {
                return toolProposal
            }
        }

        return buildFinalAnswerJson(
            answer = buildConversationalReply(lastUserMsg, lower, request.systemPrompt)
        )
    }

    private fun detectToolIntent(raw: String, lower: String): String? {
        // Delete note (destructive -> triggers approval!)
        if (("delete" in lower || "remove" in lower) && "note" in lower) {
            val query = raw.replace(Regex("(?i)delete|remove|note|the|my|called|titled"), "").trim()
                .ifBlank { "note" }
            return buildToolCallJson(
                plan = "Delete matching note (requires user confirmation).",
                toolName = "notes.delete",
                args = buildJsonObject { put("title", query) }
            )
        }

        // Search notes
        if (("search" in lower || "find" in lower || "list" in lower || "show" in lower) && "note" in lower) {
            val query = raw.replace(Regex("(?i)search|find|list|show|notes?|for|my|all"), "").trim()
            return buildToolCallJson(
                plan = "Search local notes.",
                toolName = "notes.search",
                args = buildJsonObject { put("query", query) }
            )
        }

        // Create note
        if (("note" in lower || "write down" in lower || "save" in lower) &&
            ("create" in lower || "take" in lower || "add" in lower || "make" in lower || "save" in lower || "write" in lower)
        ) {
            val cleaned = raw
                .replace(Regex("(?i)^(please\\s+)?(create|take|add|make|save|write\\s+down)\\s+(a\\s+)?(note\\s+)?(that\\s+|about\\s+|saying\\s+)?"), "")
                .trim()
                .ifBlank { raw }
            val title = cleaned.split(Regex("[.!?\\n]")).firstOrNull()?.take(48)?.trim().orEmpty()
                .ifBlank { "Quick Note" }
            return buildToolCallJson(
                plan = "Save a local note.",
                toolName = "notes.create",
                args = buildJsonObject {
                    put("title", title)
                    put("body", cleaned)
                }
            )
        }

        // Cancel reminder (destructive/requires confirmation)
        if (("cancel" in lower || "delete" in lower) && "reminder" in lower) {
            val title = raw.replace(Regex("(?i)cancel|delete|reminder|the|my"), "").trim()
                .ifBlank { "reminder" }
            return buildToolCallJson(
                plan = "Cancel matching reminder.",
                toolName = "reminders.cancel",
                args = buildJsonObject { put("title", title) }
            )
        }

        // Complete reminder
        if (("complete" in lower || "done" in lower || "finish" in lower) && "reminder" in lower) {
            val title = raw.replace(Regex("(?i)complete|mark|done|finish|reminder|the|my|as"), "").trim()
                .ifBlank { "reminder" }
            return buildToolCallJson(
                plan = "Mark reminder as completed.",
                toolName = "reminders.complete",
                args = buildJsonObject { put("title", title) }
            )
        }

        // List reminders
        if (("list" in lower || "show" in lower || "what" in lower) && "reminder" in lower) {
            return buildToolCallJson(
                plan = "List scheduled reminders.",
                toolName = "reminders.list",
                args = buildJsonObject { put("includeCompleted", false) }
            )
        }

        // Create reminder
        if ("remind" in lower || ("reminder" in lower && ("create" in lower || "set" in lower || "add" in lower))) {
            val dueAt = DateTimeParser.parse(raw)?.toString() ?: "in 1 hour"
            val parsedIso = DateTimeParser.parse(dueAt)?.toString() ?: dueAt
            val title = raw
                .replace(Regex("(?i)^(please\\s+)?(remind\\s+me\\s+(to\\s+)?|set\\s+(a\\s+)?reminder\\s+(to\\s+|for\\s+)?)"), "")
                .replace(Regex("(?i)\\b(in\\s+\\d+\\s*(min|mins|minute|minutes|hr|hrs|hour|hours|day|days)|tomorrow|today|at\\s+\\d{1,2}(:\\d{2})?\\s*(am|pm)?)\\b"), "")
                .trim()
                .ifBlank { "Reminder" }
            return buildToolCallJson(
                plan = "Create and schedule a local reminder.",
                toolName = "reminders.create",
                args = buildJsonObject {
                    put("title", title)
                    put("due_at", parsedIso)
                }
            )
        }

        // Files: list or search or summarize
        if ("file" in lower || "document" in lower || "pdf" in lower) {
            if ("list" in lower || "selected" in lower || "which" in lower) {
                return buildToolCallJson(
                    plan = "List user-selected documents.",
                    toolName = "files.list_selected",
                    args = JsonObject(emptyMap())
                )
            }
            if ("summarize" in lower || "summary" in lower) {
                val query = raw.replace(Regex("(?i)summarize|summary|of|the|document|file|pdf"), "").trim()
                return buildToolCallJson(
                    plan = "Summarize selected document.",
                    toolName = "files.summarize",
                    args = buildJsonObject { put("query", query) }
                )
            }
            val query = raw.replace(Regex("(?i)search|find|in|my|documents?|files?|pdfs?|for"), "").trim()
            return buildToolCallJson(
                plan = "Search user-selected local documents.",
                toolName = "files.search",
                args = buildJsonObject { put("query", query) }
            )
        }

        // Apps: list installed apps
        if (("list" in lower || "show" in lower) && "app" in lower) {
            return buildToolCallJson(
                plan = "List installed launchable apps.",
                toolName = "apps.list",
                args = JsonObject(emptyMap())
            )
        }

        // Maps search
        if ("navigate to " in lower || "directions to " in lower || ("maps" in lower && "search" in lower)) {
            val query = raw.replace(Regex("(?i)(navigate|directions)\\s+to|search\\s+maps\\s+for|in\\s+maps"), "").trim()
            return buildToolCallJson(
                plan = "Search location in Maps.",
                toolName = "intents.maps_search",
                args = buildJsonObject { put("query", query.ifBlank { raw }) }
            )
        }

        // Web search (only succeeds when Online Tools toggle is enabled)
        if (lower.startsWith("search web ") || lower.startsWith("web search ") || lower.startsWith("look up ")) {
            val query = raw.replace(Regex("(?i)^(search\\s+web|web\\s+search|look\\s+up)\\s+(for\\s+)?"), "").trim()
            return buildToolCallJson(
                plan = "Search the web via web.search.",
                toolName = "web.search",
                args = buildJsonObject { put("query", query.ifBlank { raw }) }
            )
        }

        // Launch app
        if (lower.startsWith("open ") || lower.startsWith("launch ")) {
            val target = raw.replace(Regex("(?i)^(open|launch)\\s+"), "").trim()
            if (target.startsWith("http://") || target.startsWith("https://") || "." in target) {
                return buildToolCallJson(
                    plan = "Open URL via Android intent.",
                    toolName = "intents.open_url",
                    args = buildJsonObject { put("url", target) }
                )
            }
            return buildToolCallJson(
                plan = "Launch $target app.",
                toolName = "apps.launch",
                args = buildJsonObject { put("app", target) }
            )
        }

        return null
    }

    private fun buildConversationalReply(raw: String, lower: String, systemPrompt: String): String {
        return when {
            "hello" in lower || "hi" in lower || "hey" in lower ->
                "Hello! I'm AURA, your offline-first Android assistant. I can take notes, schedule reminders, search your selected documents, and manage your local memory."
            "memory" in lower && ("what" in lower || "know" in lower || "remember" in lower) -> {
                val memSection = systemPrompt.substringAfter("Relevant local memories:", "").trim()
                if (memSection.isNotBlank()) {
                    "Here is what I have in your local memory:\n$memSection"
                } else {
                    "I don't have any saved memories matching that yet. You can add or approve memories in the Memory tab."
                }
            }
            "help" in lower || "what can you do" in lower ->
                "I run locally on your device and can:\n" +
                    "• Create, search, and delete notes (with confirmation for deletion)\n" +
                    "• Create, list, complete, and cancel reminders with background notifications\n" +
                    "• Search and summarize documents you select via Android's file picker\n" +
                    "• Store and inspect long-term memories with source tracking"
            else ->
                "I received your request: \"$raw\". Try asking me to create a note, set a reminder (e.g. \"Remind me to call Mom tomorrow at 9am\"), or search your selected documents."
        }
    }

    private fun buildToolCallJson(plan: String, toolName: String, args: JsonObject): String {
        val root = buildJsonObject {
            put("type", JsonPrimitive("tool_call"))
            put("plan", JsonPrimitive(plan))
            put("tool", JsonPrimitive(toolName))
            put("arguments", args)
        }
        return root.toString()
    }

    private fun buildFinalAnswerJson(answer: String): String {
        val root = buildJsonObject {
            put("type", JsonPrimitive("final_answer"))
            put("answer", JsonPrimitive(answer))
        }
        return root.toString()
    }
}
