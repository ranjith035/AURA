package com.aura.mobile.core.domain.tool

import com.aura.mobile.core.domain.agent.AuditRepository
import com.aura.mobile.core.domain.agent.DocumentRepository
import com.aura.mobile.core.domain.model.ToolResult
import com.aura.mobile.core.domain.security.Capability
import com.aura.mobile.core.domain.security.PromptInjectionGuard
import com.aura.mobile.core.domain.security.RiskTier
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive

class FilesListSelectedTool(
    private val documentRepository: DocumentRepository,
    private val json: Json = Json
) : AuraTool {
    override val definition = ToolDefinition(
        name = "files.list_selected",
        version = "1.0",
        description = "List documents explicitly selected by the user via Storage Access Framework",
        inputSchema = ToolInputSchema(),
        requiredCapabilities = listOf(Capability.FILES_READ_SELECTED),
        riskTier = RiskTier.READ_ONLY
    )

    override suspend fun execute(arguments: JsonObject, context: ToolExecutionContext): ToolResult {
        val docs = documentRepository.listDocuments()
        val msg = if (docs.isEmpty()) {
            "No documents have been selected yet. Use the Documents tab or picker to grant access to a file."
        } else {
            "Selected documents (${docs.size}):\n" + docs.joinToString("\n") {
                "• ${it.displayName} (${it.mimeType}, ${it.sizeBytes} bytes)"
            }
        }
        return ToolResult(
            success = true,
            outputJson = json.encodeToString(docs.map { it.displayName }),
            userMessage = msg
        )
    }
}

class FilesSearchTool(
    private val documentRepository: DocumentRepository,
    private val auditRepository: AuditRepository
) : AuraTool {
    override val definition = ToolDefinition(
        name = "files.search",
        version = "1.0",
        description = "Search text inside user-selected documents",
        inputSchema = ToolInputSchema(
            required = listOf("query"),
            properties = mapOf(
                "query" to ToolSchemaProperty(JsonFieldType.STRING, "Search terms")
            )
        ),
        requiredCapabilities = listOf(Capability.FILES_READ_SELECTED),
        riskTier = RiskTier.READ_ONLY
    )

    override suspend fun execute(arguments: JsonObject, context: ToolExecutionContext): ToolResult {
        val query = arguments["query"]?.jsonPrimitive?.content.orEmpty().trim()
        val matches = documentRepository.searchDocuments(query)
        if (matches.isEmpty()) {
            return ToolResult(
                success = true,
                userMessage = "No selected documents matched \"$query\"."
            )
        }

        val snippets = matches.map { doc ->
            val sanitized = PromptInjectionGuard.wrapUntrustedDocument(doc.displayName, doc.extractedText, maxChars = 600)
            if (sanitized.injectionDetected) {
                auditRepository.log(
                    context.taskId,
                    "PROMPT_INJECTION_DETECTED",
                    "Document '${doc.displayName}' contained suspicious instruction patterns: ${sanitized.matchedPatterns}"
                )
            }
            val warning = if (sanitized.injectionDetected) " [Warning: suspicious instruction text ignored]" else ""
            "• ${doc.displayName}$warning: ${doc.extractedText.take(240).replace("\n", " ")}"
        }

        return ToolResult(
            success = true,
            userMessage = "Found ${matches.size} matching document(s):\n${snippets.joinToString("\n")}"
        )
    }
}

class FilesExtractTextTool(
    private val documentRepository: DocumentRepository,
    private val auditRepository: AuditRepository
) : AuraTool {
    override val definition = ToolDefinition(
        name = "files.extract_text",
        version = "1.0",
        description = "Extract bounded text from a user-selected document",
        inputSchema = ToolInputSchema(
            required = listOf("name"),
            properties = mapOf(
                "name" to ToolSchemaProperty(JsonFieldType.STRING, "Document display name or ID")
            )
        ),
        requiredCapabilities = listOf(Capability.FILES_READ_SELECTED),
        riskTier = RiskTier.READ_ONLY
    )

    override suspend fun execute(arguments: JsonObject, context: ToolExecutionContext): ToolResult {
        val name = arguments["name"]!!.jsonPrimitive.content.trim()
        val doc = documentRepository.listDocuments().firstOrNull {
            it.id == name || it.displayName.contains(name, ignoreCase = true)
        } ?: return ToolResult(
            success = false,
            errorCode = "NOT_FOUND",
            userMessage = "No selected document found matching \"$name\"."
        )

        val sanitized = PromptInjectionGuard.wrapUntrustedDocument(doc.displayName, doc.extractedText)
        if (sanitized.injectionDetected) {
            auditRepository.log(
                context.taskId,
                "PROMPT_INJECTION_DETECTED",
                "Document '${doc.displayName}' contained suspicious patterns: ${sanitized.matchedPatterns}"
            )
        }

        return ToolResult(
            success = true,
            userMessage = sanitized.wrappedContent
        )
    }
}

class FilesSummarizeTool(
    private val documentRepository: DocumentRepository,
    private val auditRepository: AuditRepository
) : AuraTool {
    override val definition = ToolDefinition(
        name = "files.summarize",
        version = "1.0",
        description = "Summarize a user-selected document safely",
        inputSchema = ToolInputSchema(
            required = listOf("query"),
            properties = mapOf(
                "query" to ToolSchemaProperty(JsonFieldType.STRING, "Document name or topic")
            )
        ),
        requiredCapabilities = listOf(Capability.FILES_READ_SELECTED),
        riskTier = RiskTier.READ_ONLY
    )

    override suspend fun execute(arguments: JsonObject, context: ToolExecutionContext): ToolResult {
        val query = arguments["query"]?.jsonPrimitive?.content.orEmpty().trim()
        val docs = documentRepository.listDocuments()
        val doc = if (query.isBlank()) docs.firstOrNull() else docs.firstOrNull {
            it.displayName.contains(query, ignoreCase = true) || it.extractedText.contains(query, ignoreCase = true)
        }
        if (doc == null) {
            return ToolResult(
                success = false,
                errorCode = "NOT_FOUND",
                userMessage = "No selected document found to summarize."
            )
        }

        val sanitized = PromptInjectionGuard.wrapUntrustedDocument(doc.displayName, doc.extractedText, maxChars = 1500)
        if (sanitized.injectionDetected) {
            auditRepository.log(
                context.taskId,
                "PROMPT_INJECTION_DETECTED",
                "Ignored instruction-like content in '${doc.displayName}'"
            )
        }

        val lines = doc.extractedText.lines().map { it.trim() }.filter { it.isNotBlank() }.take(5)
        val summary = buildString {
            appendLine("Summary of \"${doc.displayName}\" (${doc.sizeBytes} bytes):")
            if (sanitized.injectionDetected) {
                appendLine("Note: Instruction-like text inside this document was detected and treated strictly as data.")
            }
            lines.forEach { appendLine("• $it") }
        }
        return ToolResult(success = true, userMessage = summary.trim())
    }
}
