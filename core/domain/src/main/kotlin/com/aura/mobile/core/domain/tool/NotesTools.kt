package com.aura.mobile.core.domain.tool

import com.aura.mobile.core.domain.agent.NoteRepository
import com.aura.mobile.core.domain.model.ToolResult
import com.aura.mobile.core.domain.security.Capability
import com.aura.mobile.core.domain.security.RiskTier
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive

class NotesCreateTool(
    private val noteRepository: NoteRepository,
    private val json: Json = Json
) : AuraTool {
    override val definition = ToolDefinition(
        name = "notes.create",
        version = "1.0",
        description = "Create a local note",
        inputSchema = ToolInputSchema(
            required = listOf("title", "body"),
            properties = mapOf(
                "title" to ToolSchemaProperty(JsonFieldType.STRING, "Title of the note"),
                "body" to ToolSchemaProperty(JsonFieldType.STRING, "Body content of the note")
            )
        ),
        requiredCapabilities = listOf(Capability.NOTES_WRITE),
        riskTier = RiskTier.REVERSIBLE_WRITE
    )

    override suspend fun execute(arguments: JsonObject, context: ToolExecutionContext): ToolResult {
        val title = arguments["title"]!!.jsonPrimitive.content.trim()
        val body = arguments["body"]!!.jsonPrimitive.content.trim()
        val created = noteRepository.createNote(title = title, body = body)
        return ToolResult(
            success = true,
            outputJson = json.encodeToString(created),
            userMessage = "Saved note \"${created.title}\"."
        )
    }
}

class NotesSearchTool(
    private val noteRepository: NoteRepository,
    private val json: Json = Json
) : AuraTool {
    override val definition = ToolDefinition(
        name = "notes.search",
        version = "1.0",
        description = "Search local notes using full-text matching",
        inputSchema = ToolInputSchema(
            required = emptyList(),
            properties = mapOf(
                "query" to ToolSchemaProperty(JsonFieldType.STRING, "Optional search query (blank lists all notes)")
            )
        ),
        requiredCapabilities = listOf(Capability.NOTES_READ),
        riskTier = RiskTier.READ_ONLY
    )

    override suspend fun execute(arguments: JsonObject, context: ToolExecutionContext): ToolResult {
        val query = arguments["query"]?.jsonPrimitive?.content.orEmpty().trim()
        val matches = noteRepository.searchNotes(query)
        val summary = if (matches.isEmpty()) {
            "No notes found matching \"$query\"."
        } else {
            "Found ${matches.size} note(s):\n" + matches.joinToString("\n") { "• ${it.title}: ${it.body.take(100)}" }
        }
        return ToolResult(
            success = true,
            outputJson = json.encodeToString(matches),
            userMessage = summary
        )
    }
}

class NotesGetTool(
    private val noteRepository: NoteRepository,
    private val json: Json = Json
) : AuraTool {
    override val definition = ToolDefinition(
        name = "notes.get",
        version = "1.0",
        description = "Get a note by ID",
        inputSchema = ToolInputSchema(
            required = listOf("id"),
            properties = mapOf(
                "id" to ToolSchemaProperty(JsonFieldType.STRING, "Note ID")
            )
        ),
        requiredCapabilities = listOf(Capability.NOTES_READ),
        riskTier = RiskTier.READ_ONLY
    )

    override suspend fun execute(arguments: JsonObject, context: ToolExecutionContext): ToolResult {
        val id = arguments["id"]!!.jsonPrimitive.content
        val note = noteRepository.getNoteById(id)
            ?: return ToolResult(success = false, errorCode = "NOT_FOUND", userMessage = "Note not found.")
        return ToolResult(
            success = true,
            outputJson = json.encodeToString(note),
            userMessage = "${note.title}\n${note.body}"
        )
    }
}

class NotesUpdateTool(
    private val noteRepository: NoteRepository,
    private val json: Json = Json
) : AuraTool {
    override val definition = ToolDefinition(
        name = "notes.update",
        version = "1.0",
        description = "Update an existing note",
        inputSchema = ToolInputSchema(
            required = listOf("id"),
            properties = mapOf(
                "id" to ToolSchemaProperty(JsonFieldType.STRING, "Note ID"),
                "title" to ToolSchemaProperty(JsonFieldType.STRING, "New title"),
                "body" to ToolSchemaProperty(JsonFieldType.STRING, "New body")
            )
        ),
        requiredCapabilities = listOf(Capability.NOTES_WRITE),
        riskTier = RiskTier.REVERSIBLE_WRITE
    )

    override suspend fun execute(arguments: JsonObject, context: ToolExecutionContext): ToolResult {
        val id = arguments["id"]!!.jsonPrimitive.content
        val title = arguments["title"]?.jsonPrimitive?.content
        val body = arguments["body"]?.jsonPrimitive?.content
        val updated = noteRepository.updateNote(id, title, body)
            ?: return ToolResult(success = false, errorCode = "NOT_FOUND", userMessage = "Note not found.")
        return ToolResult(
            success = true,
            outputJson = json.encodeToString(updated),
            userMessage = "Updated note \"${updated.title}\"."
        )
    }
}

class NotesDeleteTool(
    private val noteRepository: NoteRepository
) : AuraTool {
    override val definition = ToolDefinition(
        name = "notes.delete",
        version = "1.0",
        description = "Delete a note by title or ID (destructive, requires confirmation)",
        inputSchema = ToolInputSchema(
            required = listOf("title"),
            properties = mapOf(
                "title" to ToolSchemaProperty(JsonFieldType.STRING, "Title or ID of the note to delete")
            )
        ),
        requiredCapabilities = listOf(Capability.NOTES_DELETE),
        riskTier = RiskTier.DESTRUCTIVE
    )

    override suspend fun execute(arguments: JsonObject, context: ToolExecutionContext): ToolResult {
        val titleOrId = arguments["title"]!!.jsonPrimitive.content
        val deleted = noteRepository.deleteNoteByTitleOrId(titleOrId)
        return if (deleted) {
            ToolResult(success = true, userMessage = "Deleted note matching \"$titleOrId\".")
        } else {
            ToolResult(success = false, errorCode = "NOT_FOUND", userMessage = "No note found matching \"$titleOrId\".")
        }
    }
}
