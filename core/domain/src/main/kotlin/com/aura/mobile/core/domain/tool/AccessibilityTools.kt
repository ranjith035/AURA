package com.aura.mobile.core.domain.tool

import com.aura.mobile.core.domain.model.ToolResult
import com.aura.mobile.core.domain.security.Capability
import com.aura.mobile.core.domain.security.RiskTier
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

@Serializable
data class UiElementNode(
    val index: Int,
    val text: String = "",
    val contentDescription: String = "",
    val viewId: String = "",
    val className: String = "",
    val clickable: Boolean = false,
    val editable: Boolean = false,
    val boundsLeft: Int,
    val boundsTop: Int,
    val boundsRight: Int,
    val boundsBottom: Int,
    val centerX: Int,
    val centerY: Int
)

@Serializable
data class ScreenHierarchySnapshot(
    val packageName: String,
    val elements: List<UiElementNode>
)

interface AccessibilityBridge {
    fun isServiceEnabled(): Boolean
    fun openAccessibilitySettings()
    fun captureScreenHierarchy(): ScreenHierarchySnapshot?
    fun tapAt(x: Int, y: Int): Boolean
    fun clickByText(text: String): Boolean
}

class ScreenReadHierarchyTool(
    private val bridge: AccessibilityBridge,
    private val json: Json = Json
) : AuraTool {
    override val definition = ToolDefinition(
        name = "screen.read_hierarchy",
        version = "1.0",
        description = "Read the active screen's UI hierarchy, labels, and (x, y) center coordinates",
        inputSchema = ToolInputSchema(),
        requiredCapabilities = listOf(Capability.ACCESSIBILITY_READ),
        riskTier = RiskTier.READ_ONLY
    )

    override suspend fun execute(arguments: JsonObject, context: ToolExecutionContext): ToolResult {
        if (!bridge.isServiceEnabled()) {
            return ToolResult(
                success = false,
                errorCode = "ACCESSIBILITY_DISABLED",
                userMessage = "AURA Accessibility Bridge is disabled. Enable it in Settings -> Accessibility Bridge."
            )
        }
        val snapshot = bridge.captureScreenHierarchy()
            ?: return ToolResult(
                success = false,
                errorCode = "NO_ACTIVE_WINDOW",
                userMessage = "No active window hierarchy is available right now."
            )

        val summary = buildString {
            appendLine("Active app: ${snapshot.packageName} (${snapshot.elements.size} elements)")
            snapshot.elements.take(30).forEach { el ->
                val label = el.text.ifBlank { el.contentDescription }.ifBlank { el.viewId.substringAfterLast('/') }
                val flags = buildList {
                    if (el.clickable) add("clickable")
                    if (el.editable) add("editable")
                }.joinToString(",")
                appendLine("[${el.index}] \"$label\" ($flags) @ (${el.centerX}, ${el.centerY})")
            }
        }.trim()

        return ToolResult(
            success = true,
            outputJson = json.encodeToString(snapshot),
            userMessage = summary
        )
    }
}

class ScreenTapTool(
    private val bridge: AccessibilityBridge
) : AuraTool {
    override val definition = ToolDefinition(
        name = "screen.tap",
        version = "1.0",
        description = "Tap a screen coordinate (x, y) via Accessibility (requires user approval)",
        inputSchema = ToolInputSchema(
            required = listOf("x", "y"),
            properties = mapOf(
                "x" to ToolSchemaProperty(JsonFieldType.INTEGER, "Screen X coordinate in pixels"),
                "y" to ToolSchemaProperty(JsonFieldType.INTEGER, "Screen Y coordinate in pixels")
            )
        ),
        requiredCapabilities = listOf(Capability.ACCESSIBILITY_INTERACT),
        riskTier = RiskTier.DESTRUCTIVE
    )

    override suspend fun execute(arguments: JsonObject, context: ToolExecutionContext): ToolResult {
        if (!bridge.isServiceEnabled()) {
            return ToolResult(
                success = false,
                errorCode = "ACCESSIBILITY_DISABLED",
                userMessage = "AURA Accessibility Bridge is disabled. Enable it in Settings -> Accessibility Bridge."
            )
        }
        val x = arguments["x"]?.jsonPrimitive?.intOrNull
        val y = arguments["y"]?.jsonPrimitive?.intOrNull
        if (x == null || y == null || x < 0 || y < 0) {
            return ToolResult(
                success = false,
                errorCode = "INVALID_COORDINATES",
                userMessage = "Invalid tap coordinates."
            )
        }

        val ok = bridge.tapAt(x, y)
        return if (ok) {
            ToolResult(success = true, userMessage = "Tapped screen at ($x, $y).")
        } else {
            ToolResult(success = false, errorCode = "TAP_FAILED", userMessage = "Failed to dispatch tap at ($x, $y).")
        }
    }
}

class ScreenClickTextTool(
    private val bridge: AccessibilityBridge
) : AuraTool {
    override val definition = ToolDefinition(
        name = "screen.click_text",
        version = "1.0",
        description = "Find a visible UI element by label/text and click it via Accessibility (requires approval)",
        inputSchema = ToolInputSchema(
            required = listOf("text"),
            properties = mapOf(
                "text" to ToolSchemaProperty(JsonFieldType.STRING, "Visible label or content description to click")
            )
        ),
        requiredCapabilities = listOf(Capability.ACCESSIBILITY_INTERACT),
        riskTier = RiskTier.DESTRUCTIVE
    )

    override suspend fun execute(arguments: JsonObject, context: ToolExecutionContext): ToolResult {
        if (!bridge.isServiceEnabled()) {
            return ToolResult(
                success = false,
                errorCode = "ACCESSIBILITY_DISABLED",
                userMessage = "AURA Accessibility Bridge is disabled. Enable it in Settings -> Accessibility Bridge."
            )
        }
        val text = arguments["text"]!!.jsonPrimitive.content.trim()
        val ok = bridge.clickByText(text)
        return if (ok) {
            ToolResult(success = true, userMessage = "Clicked UI element matching \"$text\".")
        } else {
            ToolResult(success = false, errorCode = "ELEMENT_NOT_FOUND", userMessage = "No clickable element matched \"$text\".")
        }
    }
}
