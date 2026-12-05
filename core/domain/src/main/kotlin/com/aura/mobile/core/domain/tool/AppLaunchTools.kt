package com.aura.mobile.core.domain.tool

import com.aura.mobile.core.domain.agent.DateTimeParser
import com.aura.mobile.core.domain.model.ToolResult
import com.aura.mobile.core.domain.security.Capability
import com.aura.mobile.core.domain.security.RiskTier
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive

@Serializable
data class InstalledAppInfo(
    val appName: String,
    val packageName: String
)

interface AppLauncherBridge {
    fun listLaunchableApps(): List<InstalledAppInfo>
    fun launchApp(appNameOrPackage: String): InstalledAppInfo?
    fun openUrl(url: String): Boolean
    fun searchMaps(query: String): Boolean
    fun createCalendarEvent(title: String, startEpochMs: Long, notes: String): Boolean
    fun shareText(text: String, title: String): Boolean
}

class AppsListTool(
    private val bridge: AppLauncherBridge,
    private val json: Json = Json
) : AuraTool {
    override val definition = ToolDefinition(
        name = "apps.list",
        version = "1.0",
        description = "List installed launchable apps on the phone",
        inputSchema = ToolInputSchema(
            required = emptyList(),
            properties = mapOf(
                "filter" to ToolSchemaProperty(JsonFieldType.STRING, "Optional name filter")
            )
        ),
        requiredCapabilities = listOf(Capability.APPS_READ),
        riskTier = RiskTier.READ_ONLY
    )

    override suspend fun execute(arguments: JsonObject, context: ToolExecutionContext): ToolResult {
        val filter = arguments["filter"]?.jsonPrimitive?.content?.trim().orEmpty()
        val apps = bridge.listLaunchableApps().filter {
            filter.isBlank() || it.appName.contains(filter, ignoreCase = true) ||
                it.packageName.contains(filter, ignoreCase = true)
        }
        val msg = if (apps.isEmpty()) {
            "No launchable apps matched \"$filter\"."
        } else {
            "Installed apps (${apps.size}):\n" + apps.take(25).joinToString("\n") { "• ${it.appName} (${it.packageName})" }
        }
        return ToolResult(
            success = true,
            outputJson = json.encodeToString(apps.take(50)),
            userMessage = msg
        )
    }
}

class AppsLaunchTool(
    private val bridge: AppLauncherBridge,
    private val json: Json = Json
) : AuraTool {
    override val definition = ToolDefinition(
        name = "apps.launch",
        version = "1.0",
        description = "Launch an installed Android app by name or package name",
        inputSchema = ToolInputSchema(
            required = listOf("app"),
            properties = mapOf(
                "app" to ToolSchemaProperty(JsonFieldType.STRING, "App name (e.g. YouTube, Settings, Chrome) or package name")
            )
        ),
        requiredCapabilities = listOf(Capability.APPS_LAUNCH),
        riskTier = RiskTier.REVERSIBLE_WRITE
    )

    override suspend fun execute(arguments: JsonObject, context: ToolExecutionContext): ToolResult {
        val target = arguments["app"]!!.jsonPrimitive.content.trim()
        val launched = bridge.launchApp(target)
            ?: return ToolResult(
                success = false,
                errorCode = "APP_NOT_FOUND",
                userMessage = "Could not find an installed app matching \"$target\"."
            )
        return ToolResult(
            success = true,
            outputJson = json.encodeToString(launched),
            userMessage = "Opened ${launched.appName} (${launched.packageName})."
        )
    }
}

class IntentsOpenUrlTool(
    private val bridge: AppLauncherBridge
) : AuraTool {
    override val definition = ToolDefinition(
        name = "intents.open_url",
        version = "1.0",
        description = "Open an HTTPS URL in the user's browser or target app",
        inputSchema = ToolInputSchema(
            required = listOf("url"),
            properties = mapOf(
                "url" to ToolSchemaProperty(JsonFieldType.STRING, "HTTPS URL to open")
            )
        ),
        requiredCapabilities = listOf(Capability.APPS_LAUNCH),
        riskTier = RiskTier.REVERSIBLE_WRITE
    )

    override suspend fun execute(arguments: JsonObject, context: ToolExecutionContext): ToolResult {
        val rawUrl = arguments["url"]!!.jsonPrimitive.content.trim()
        val url = if (rawUrl.startsWith("http://") || rawUrl.startsWith("https://")) rawUrl else "https://$rawUrl"
        val opened = bridge.openUrl(url)
        return if (opened) {
            ToolResult(success = true, userMessage = "Opened $url.")
        } else {
            ToolResult(success = false, errorCode = "INTENT_FAILED", userMessage = "No app available to open $url.")
        }
    }
}

class IntentsMapsSearchTool(
    private val bridge: AppLauncherBridge
) : AuraTool {
    override val definition = ToolDefinition(
        name = "intents.maps_search",
        version = "1.0",
        description = "Search a place or address in Maps",
        inputSchema = ToolInputSchema(
            required = listOf("query"),
            properties = mapOf(
                "query" to ToolSchemaProperty(JsonFieldType.STRING, "Place, business, or address")
            )
        ),
        requiredCapabilities = listOf(Capability.APPS_LAUNCH),
        riskTier = RiskTier.REVERSIBLE_WRITE
    )

    override suspend fun execute(arguments: JsonObject, context: ToolExecutionContext): ToolResult {
        val query = arguments["query"]!!.jsonPrimitive.content.trim()
        val opened = bridge.searchMaps(query)
        return if (opened) {
            ToolResult(success = true, userMessage = "Opened Maps search for \"$query\".")
        } else {
            ToolResult(success = false, errorCode = "INTENT_FAILED", userMessage = "No maps app available for \"$query\".")
        }
    }
}

class IntentsCreateCalendarEventTool(
    private val bridge: AppLauncherBridge
) : AuraTool {
    override val definition = ToolDefinition(
        name = "intents.create_calendar_event",
        version = "1.0",
        description = "Open Android Calendar with a pre-filled event",
        inputSchema = ToolInputSchema(
            required = listOf("title", "start_time"),
            properties = mapOf(
                "title" to ToolSchemaProperty(JsonFieldType.STRING, "Event title"),
                "start_time" to ToolSchemaProperty(JsonFieldType.STRING, "Start date/time (e.g. tomorrow at 10am or ISO-8601)"),
                "notes" to ToolSchemaProperty(JsonFieldType.STRING, "Optional event description")
            )
        ),
        requiredCapabilities = listOf(Capability.APPS_LAUNCH),
        riskTier = RiskTier.REVERSIBLE_WRITE
    )

    override suspend fun execute(arguments: JsonObject, context: ToolExecutionContext): ToolResult {
        val title = arguments["title"]!!.jsonPrimitive.content.trim()
        val startRaw = arguments["start_time"]!!.jsonPrimitive.content.trim()
        val notes = arguments["notes"]?.jsonPrimitive?.content.orEmpty()
        val startInstant = DateTimeParser.parse(startRaw)
            ?: return ToolResult(
                success = false,
                errorCode = "INVALID_DATETIME",
                userMessage = "Could not parse event start time \"$startRaw\"."
            )

        val opened = bridge.createCalendarEvent(title, startInstant.toEpochMilliseconds(), notes)
        return if (opened) {
            ToolResult(success = true, userMessage = "Opened Calendar to save \"$title\".")
        } else {
            ToolResult(success = false, errorCode = "INTENT_FAILED", userMessage = "No Calendar app available.")
        }
    }
}

class IntentsShareTextTool(
    private val bridge: AppLauncherBridge
) : AuraTool {
    override val definition = ToolDefinition(
        name = "intents.share_text",
        version = "1.0",
        description = "Open Android share sheet to share text to another app (requires approval)",
        inputSchema = ToolInputSchema(
            required = listOf("text"),
            properties = mapOf(
                "text" to ToolSchemaProperty(JsonFieldType.STRING, "Text to share"),
                "title" to ToolSchemaProperty(JsonFieldType.STRING, "Optional share title")
            )
        ),
        requiredCapabilities = listOf(Capability.APPS_LAUNCH),
        riskTier = RiskTier.EXTERNAL_COMMUNICATION
    )

    override suspend fun execute(arguments: JsonObject, context: ToolExecutionContext): ToolResult {
        val text = arguments["text"]!!.jsonPrimitive.content
        val title = arguments["title"]?.jsonPrimitive?.content ?: "Share via AURA"
        val opened = bridge.shareText(text, title)
        return if (opened) {
            ToolResult(success = true, userMessage = "Opened Android share sheet.")
        } else {
            ToolResult(success = false, errorCode = "INTENT_FAILED", userMessage = "Could not open share sheet.")
        }
    }
}
