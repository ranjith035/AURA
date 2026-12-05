package com.aura.mobile.web

import com.aura.mobile.core.domain.tool.WebClientBridge
import com.aura.mobile.core.domain.tool.WebSearchResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Lightweight HTTPS web client for opt-in `web.search` and `web.fetch`.
 * Only invoked when PolicyEngine grants Capability.WEB_ACCESS (Online Tools toggle ON).
 */
class AndroidWebClientBridge(
    private val json: Json = Json { ignoreUnknownKeys = true }
) : WebClientBridge {

    override suspend fun search(query: String): List<WebSearchResult> = withContext(Dispatchers.IO) {
        val encoded = URLEncoder.encode(query, "UTF-8")

        // 1. Try DuckDuckGo HTML endpoint for organic web results
        val htmlResults = runCatching {
            val html = downloadText("https://html.duckduckgo.com/html/?q=$encoded", maxBytes = 160 * 1024)
            parseDuckDuckGoHtml(html)
        }.getOrDefault(emptyList())

        if (htmlResults.isNotEmpty()) return@withContext htmlResults

        // 2. Fallback to DuckDuckGo Instant Answer JSON API
        runCatching {
            val rawJson = downloadText("https://api.duckduckgo.com/?q=$encoded&format=json&no_html=1&skip_disambig=1", maxBytes = 64 * 1024)
            parseDuckDuckGoInstantJson(rawJson)
        }.getOrDefault(emptyList())
    }

    override suspend fun fetchText(url: String): String = withContext(Dispatchers.IO) {
        require(url.startsWith("https://")) { "Only HTTPS URLs are permitted." }
        val rawHtml = downloadText(url, maxBytes = 128 * 1024)
        stripHtml(rawHtml).take(8_000)
    }

    private fun downloadText(urlString: String, maxBytes: Int): String {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10_000
            readTimeout = 10_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "AURA-Android/0.2 (Offline-First Assistant)")
        }
        return try {
            val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
            stream?.use { input ->
                val buffer = ByteArray(8192)
                val out = java.io.ByteArrayOutputStream()
                var total = 0
                while (total < maxBytes) {
                    val read = input.read(buffer)
                    if (read == -1) break
                    val toWrite = read.coerceAtMost(maxBytes - total)
                    out.write(buffer, 0, toWrite)
                    total += toWrite
                }
                out.toString(Charsets.UTF_8.name())
            }.orEmpty()
        } finally {
            conn.disconnect()
        }
    }

    private fun parseDuckDuckGoHtml(html: String): List<WebSearchResult> {
        val linkRegex = Regex("""<a[^>]*class="result__a"[^>]*href="([^"]+)"[^>]*>(.*?)</a>""", RegexOption.DOT_MATCHES_ALL)
        val snippetRegex = Regex("""class="result__snippet"[^>]*>(.*?)</(?:a|div|span)>""", RegexOption.DOT_MATCHES_ALL)

        val links = linkRegex.findAll(html).toList()
        val snippets = snippetRegex.findAll(html).toList()

        return links.take(5).mapIndexed { index, match ->
            val rawHref = decodeHtmlEntities(match.groupValues[1])
            val cleanUrl = unwrapDuckDuckGoRedirect(rawHref)
            val title = stripHtml(match.groupValues[2])
            val snippet = snippets.getOrNull(index)?.groupValues?.get(1)?.let { stripHtml(it) }.orEmpty()
            WebSearchResult(title = title, url = cleanUrl, snippet = snippet)
        }.filter { it.title.isNotBlank() }
    }

    private fun unwrapDuckDuckGoRedirect(href: String): String {
        val uddgMatch = Regex("""[?&]uddg=([^&]+)""").find(href)
        if (uddgMatch != null) {
            return runCatching {
                java.net.URLDecoder.decode(uddgMatch.groupValues[1], "UTF-8")
            }.getOrDefault(href)
        }
        return if (href.startsWith("//")) "https:$href" else href
    }

    private fun parseDuckDuckGoInstantJson(raw: String): List<WebSearchResult> {
        val obj = json.parseToJsonElement(raw).jsonObject
        val results = mutableListOf<WebSearchResult>()

        val abstractText = obj["AbstractText"]?.jsonPrimitive?.content.orEmpty()
        val abstractUrl = obj["AbstractURL"]?.jsonPrimitive?.content.orEmpty()
        val heading = obj["Heading"]?.jsonPrimitive?.content.orEmpty()
        if (abstractText.isNotBlank()) {
            results.add(WebSearchResult(heading.ifBlank { "Summary" }, abstractUrl, abstractText))
        }

        val topics = obj["RelatedTopics"]?.jsonArray.orEmpty()
        topics.take(4).forEach { elem ->
            val topicObj = runCatching { elem.jsonObject }.getOrNull() ?: return@forEach
            val text = topicObj["Text"]?.jsonPrimitive?.content.orEmpty()
            val firstUrl = topicObj["FirstURL"]?.jsonPrimitive?.content.orEmpty()
            if (text.isNotBlank()) {
                results.add(WebSearchResult(text.take(60), firstUrl, text))
            }
        }
        return results
    }

    private fun stripHtml(html: String): String {
        val noScripts = html
            .replace(Regex("""<script[\s\S]*?</script>""", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("""<style[\s\S]*?</style>""", RegexOption.IGNORE_CASE), " ")
        val noTags = noScripts.replace(Regex("""<[^>]+>"""), " ")
        return decodeHtmlEntities(noTags)
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    private fun decodeHtmlEntities(text: String): String = text
        .replace("&amp;", "&")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&nbsp;", " ")
}
