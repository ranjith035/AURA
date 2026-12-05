package com.aura.mobile.files

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import com.aura.mobile.core.data.util.ChecksumVerifier
import com.aura.mobile.core.domain.model.SelectedDocument
import com.aura.mobile.core.domain.model.SkillDefinition
import com.aura.mobile.core.domain.skills.SkillParser
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.datetime.Clock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

data class ImportedModelResult(
    val displayName: String,
    val localPath: String,
    val sha256: String,
    val sizeBytes: Long
)

class SafDocumentImporter(private val context: Context) {

    suspend fun importDocument(uri: Uri): SelectedDocument = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }

        val (name, size) = queryDisplayNameAndSize(uri)
        val mimeType = context.contentResolver.getType(uri) ?: "application/octet-stream"
        val extractedText = extractBoundedText(uri, mimeType, name)

        SelectedDocument(
            id = UUID.randomUUID().toString(),
            uri = uri.toString(),
            displayName = name,
            mimeType = mimeType,
            sizeBytes = size,
            extractedText = extractedText,
            addedAt = Clock.System.now()
        )
    }

    suspend fun importModelFile(uri: Uri): ImportedModelResult = withContext(Dispatchers.IO) {
        val (name, size) = queryDisplayNameAndSize(uri)
        val modelsDir = File(context.filesDir, "models").apply { mkdirs() }
        // Remove previous model files to avoid filling device storage
        modelsDir.listFiles()?.forEach { oldFile ->
            if (oldFile.name != name) oldFile.delete()
        }
        val targetFile = File(modelsDir, name)

        val digest = java.security.MessageDigest.getInstance("SHA-256")
        context.contentResolver.openInputStream(uri)?.use { input ->
            targetFile.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                var read = input.read(buffer)
                while (read != -1) {
                    digest.update(buffer, 0, read)
                    output.write(buffer, 0, read)
                    read = input.read(buffer)
                }
            }
        } ?: throw IllegalStateException("Cannot open selected model file.")

        val sha256 = digest.digest().joinToString("") { "%02x".format(it) }
        ImportedModelResult(
            displayName = name,
            localPath = targetFile.absolutePath,
            sha256 = sha256,
            sizeBytes = if (size > 0) size else targetFile.length()
        )
    }

    suspend fun importImageToCache(uri: Uri): String = withContext(Dispatchers.IO) {
        val imagesDir = File(context.cacheDir, "images").apply { mkdirs() }
        val targetFile = File(imagesDir, "${UUID.randomUUID()}.jpg")
        context.contentResolver.openInputStream(uri)?.use { input ->
            targetFile.outputStream().use { output ->
                input.copyTo(output)
            }
        } ?: throw IllegalStateException("Cannot open selected image.")
        targetFile.absolutePath
    }

    private val skillJson = Json { ignoreUnknownKeys = true; prettyPrint = true }

    suspend fun importSkillFile(uri: Uri): SkillDefinition = withContext(Dispatchers.IO) {
        val (name, _) = queryDisplayNameAndSize(uri)
        val raw = context.contentResolver.openInputStream(uri)?.use { input ->
            input.bufferedReader().readText()
        } ?: throw IllegalStateException("Cannot read selected skill file.")

        val skill = SkillParser.parse(raw, fallbackName = name)
        val skillsDir = File(context.filesDir, "skills").apply { mkdirs() }
        File(skillsDir, "${skill.name}.json").writeText(skillJson.encodeToString(skill))
        skill
    }

    suspend fun loadSavedSkills(): List<SkillDefinition> = withContext(Dispatchers.IO) {
        val skillsDir = File(context.filesDir, "skills")
        if (!skillsDir.exists()) return@withContext emptyList()
        skillsDir.listFiles { f -> f.extension == "json" }
            ?.mapNotNull { file ->
                runCatching { skillJson.decodeFromString<SkillDefinition>(file.readText()) }.getOrNull()
            }
            .orEmpty()
    }

    suspend fun deleteSavedSkill(name: String) = withContext(Dispatchers.IO) {
        val skillsDir = File(context.filesDir, "skills")
        File(skillsDir, "$name.json").delete()
    }

    private fun queryDisplayNameAndSize(uri: Uri): Pair<String, Long> {
        var name = uri.lastPathSegment ?: "document"
        var size = 0L
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIdx >= 0) name = cursor.getString(nameIdx) ?: name
                if (sizeIdx >= 0) size = cursor.getLong(sizeIdx)
            }
        }
        return name to size
    }

    private fun extractBoundedText(uri: Uri, mimeType: String, name: String): String {
        val isPdf = mimeType.equals("application/pdf", ignoreCase = true) ||
            name.endsWith(".pdf", ignoreCase = true)

        if (isPdf) {
            val pdfText = runCatching {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    PDDocument.load(input).use { doc ->
                        PDFTextStripper().apply {
                            startPage = 1
                            endPage = 15
                        }.getText(doc)
                    }
                }.orEmpty()
            }.getOrNull()

            if (!pdfText.isNullOrBlank()) {
                return pdfText.trim().take(16_000)
            }
        }

        val maxBytes = 64 * 1024
        val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
            val buffer = ByteArray(maxBytes)
            val read = input.read(buffer)
            if (read <= 0) ByteArray(0) else buffer.copyOf(read)
        } ?: ByteArray(0)

        if (bytes.isEmpty()) return "[Empty file: $name]"

        val isTextLike = mimeType.startsWith("text/") ||
            name.endsWith(".txt", ignoreCase = true) ||
            name.endsWith(".md", ignoreCase = true) ||
            name.endsWith(".csv", ignoreCase = true) ||
            name.endsWith(".json", ignoreCase = true)

        if (isTextLike) {
            return bytes.toString(Charsets.UTF_8)
        }

        // For binary/PDF files without a heavy PDF library in MVP, extract printable ASCII/UTF-8 runs
        val printable = bytes.toString(Charsets.ISO_8859_1)
            .replace(Regex("[^\\x20-\\x7E\\n\\r\\t]+"), " ")
            .replace(Regex(" {2,}"), " ")
            .trim()

        return if (printable.length >= 24) {
            printable.take(8_000)
        } else {
            "[Binary document '$name' (${bytes.size} bytes). Plain-text extraction is limited for this format.]"
        }
    }
}
