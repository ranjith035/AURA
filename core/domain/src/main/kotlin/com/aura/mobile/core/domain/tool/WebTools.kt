package com.aura.mobile.core.domain.tool

import com.aura.mobile.core.domain.agent.AuditRepository
import com.aura.mobile.core.domain.model.ToolResult
import com.aura.mobile.core.domain.security.Capability
import com.aura.mobile.core.domain.security.PromptInjectionGuard
import com.aura.mobile.core.domain.security.RiskTier
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive

@Serializable
data class WebSearchResult(
    val title: String,
    val url: String,
    val snippet: String
)

interface WebClientBridge {
    suspend fun search(query: String): List<WebSearchResult>
    suspend fun fetchText(url: String): String
}

class WebSearchTool(
    private val webClient: WebClientBridge,
    private val auditRepository: AuditRepository,
    private val json: Json = Json
) : AuraTool {
    override val definition = ToolDefinition(
        name = "web.search",
        version = "1.0",
        description = "Search the web for live information (only when Online Tools toggle is enabled)",
        inputSchema = ToolInputSchema(
            required = listOf("query"),
            properties = mapOf(
                "query" to ToolSchemaProperty(JsonFieldType.STRING, "Search query")
            )
        ),
        requiredCapabilities = listOf(Capability.WEB_ACCESS),
        riskTier = RiskTier.READ_ONLY,
        timeoutMs = 15_000L
    )

    override suspend fun execute(arguments: JsonObject, context: ToolExecutionContext): ToolResult {
        val query = arguments["query"]!!.jsonPrimitive.content.trim()
        auditRepository.log(context.taskId, "WEB_SEARCH", "Searching web for: ${query.take(80)}")

        val results = webClient.search(query)
        if (results.isEmpty()) {
            return ToolResult(
                success = true,
                outputJson = "[]",
                userMessage = "No web results found for \"$query\"."
            )
        }

        val topResults = results.take(3)
        val enrichedExcerpts = topResults.take(2).mapNotNull { item ->
            if (!item.url.startsWith("https://")) return@mapNotNull null
            val pageText = runCatching { webClient.fetchText(item.url) }.getOrNull()?.take(1_200)
            if (pageText.isNullOrBlank()) null else "Source (${item.title}): $pageText"
        }

        val formatted = buildString {
            appendLine("Web search results for \"$query\":")
            topResults.forEach { item ->
                appendLine("• ${item.title}: ${item.snippet} (${item.url})")
            }
            if (enrichedExcerpts.isNotEmpty()) {
                appendLine()
                appendLine("Extracted page content:")
                enrichedExcerpts.forEach { appendLine(it) }
            }
            appendLine()
            appendLine("Answer the user's question directly using the facts/numbers above. Do not just list links.")
        }.trim()

        val sanitized = PromptInjectionGuard.wrapUntrustedDocument("web.search", formatted, maxChars = 4_500)
        if (sanitized.injectionDetected) {
            auditRepository.log(context.taskId, "PROMPT_INJECTION_DETECTED", "Filtered suspicious text in web.search results.")
        }

        return ToolResult(
            success = true,
            outputJson = json.encodeToString(topResults),
            userMessage = sanitized.wrappedContent
        )
    }
}

class WebFetchTool(
    private val webClient: WebClientBridge,
    private val auditRepository: AuditRepository
) : AuraTool {
    override val definition = ToolDefinition(
        name = "web.fetch",
        version = "1.0",
        description = "Fetch readable text from an HTTPS URL (only when Online Tools toggle is enabled)",
        inputSchema = ToolInputSchema(
            required = listOf("url"),
            properties = mapOf(
                "url" to ToolSchemaProperty(JsonFieldType.STRING, "HTTPS URL to read")
            )
        ),
        requiredCapabilities = listOf(Capability.WEB_ACCESS),
        riskTier = RiskTier.READ_ONLY,
        timeoutMs = 15_000L
    )

    override suspend fun execute(arguments: JsonObject, context: ToolExecutionContext): ToolResult {
        val rawUrl = arguments["url"]!!.jsonPrimitive.content.trim()
        val url = if (rawUrl.startsWith("https://")) rawUrl else "https://${rawUrl.removePrefix("http://")}"
        auditRepository.log(context.taskId, "WEB_FETCH", "Fetching URL: $url")

        val text = webClient.fetchText(url)
        val sanitized = PromptInjectionGuard.wrapUntrustedDocument(url, text, maxChars = 6_000)
        if (sanitized.injectionDetected) {
            auditRepository.log(context.taskId, "PROMPT_INJECTION_DETECTED", "Ignored instruction-like content from $url")
        }

        return ToolResult(
            success = true,
            userMessage = sanitized.wrappedContent
        )
    }
}
