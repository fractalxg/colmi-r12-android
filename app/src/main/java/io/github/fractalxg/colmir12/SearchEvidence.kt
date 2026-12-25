package io.github.fractalxg.colmir12

import java.net.URI
import org.json.JSONObject

internal data class WebSource(val title: String, val uri: String)
internal data class SearchEvidence(val used: Boolean, val sources: List<WebSource>, val suggestions: String?)

internal fun safeWebLink(url: String): Boolean = runCatching {
    val parsed = URI(url)
    parsed.scheme == "https" && !parsed.host.isNullOrBlank() && parsed.userInfo == null
}.getOrDefault(false)

internal fun parseAnswer(question: String, json: JSONObject, web: Boolean): Exchange {
    val candidate = json.optJSONArray("candidates")?.optJSONObject(0)
    val parts = candidate?.optJSONObject("content")?.optJSONArray("parts")
    val answer = (0 until (parts?.length() ?: 0)).mapNotNull { index ->
        parts?.optJSONObject(index)?.takeUnless { it.optBoolean("thought") }?.optString("text")
    }.joinToString("").trim()
    if (answer.isBlank()) throw AssistantError("Sem resposta. Tente reformular sua pergunta.")
    if (!web) return Exchange(question, answer)
    val metadata = candidate?.optJSONObject("groundingMetadata")
    val chunks = metadata?.optJSONArray("groundingChunks")
    val sources = (0 until (chunks?.length() ?: 0)).mapNotNull { i ->
        val page = chunks?.optJSONObject(i)?.optJSONObject("web") ?: return@mapNotNull null
        val url = page.optString("uri")
        if (!safeWebLink(url)) return@mapNotNull null
        WebSource(page.optString("title").ifBlank { URI(url).host }, url)
    }.distinctBy { it.uri }
    val html = metadata?.optJSONObject("searchEntryPoint")?.optString("renderedContent")?.takeIf { it.isNotBlank() }
    val used = sources.isNotEmpty() || html != null || (metadata?.optJSONArray("webSearchQueries")?.length() ?: 0) > 0
    return Exchange(question, answer, search = SearchEvidence(used, sources, html))
}
