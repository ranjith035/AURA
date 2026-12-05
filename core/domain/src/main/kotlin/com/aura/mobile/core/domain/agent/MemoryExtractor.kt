package com.aura.mobile.core.domain.agent

import com.aura.mobile.core.domain.model.MemoryCategory
import com.aura.mobile.core.domain.model.MemoryItem
import kotlinx.datetime.Clock
import java.util.UUID

/**
 * Extracts explicit user preferences and durable facts for long-term memory
 * without silently storing every casual message.
 */
object MemoryExtractor {

    private val preferencePatterns = listOf(
        Regex("""(?i)\b(i\s+prefer|i\s+always|i\s+usually|my\s+favorite|please\s+remember\s+that|remember\s+that)\s+(.+)"""),
        Regex("""(?i)\b(my\s+name\s+is|i\s+live\s+in|i\s+work\s+at|i\s+work\s+as)\s+(.+)""")
    )

    fun extractCandidate(userMessage: String, sourceMessageId: String): MemoryItem? {
        val trimmed = userMessage.trim()
        if (trimmed.length < 8 || trimmed.length > 240) return null

        val matched = preferencePatterns.any { it.containsMatchIn(trimmed) }
        if (!matched) return null

        val lower = trimmed.lowercase()
        val category = when {
            "prefer" in lower || "favorite" in lower || "always" in lower -> MemoryCategory.PREFERENCE
            "work" in lower -> MemoryCategory.PROJECT_CONTEXT
            else -> MemoryCategory.USER_FACT
        }

        val cleanContent = trimmed
            .replace(Regex("""(?i)^(please\s+)?remember\s+that\s+"""), "")
            .trim()
            .replaceFirstChar { it.uppercase() }

        val now = Clock.System.now()
        return MemoryItem(
            id = UUID.randomUUID().toString(),
            content = cleanContent,
            category = category,
            sourceType = "chat_extracted",
            sourceId = sourceMessageId,
            createdAt = now,
            lastConfirmedAt = now,
            confidence = 0.9f,
            userApproved = false
        )
    }
}
