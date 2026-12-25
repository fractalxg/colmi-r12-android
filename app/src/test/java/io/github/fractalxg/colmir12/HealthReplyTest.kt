package io.github.fractalxg.colmir12

import org.json.JSONObject
import org.junit.Test

class HealthReplyTest {
    @Test fun generalQuestionsExcludeHistoryAndPrivateTurns() {
        val prior = listOf(Exchange("privado", "privado"), Exchange("geral", "resposta", sharedHistory = false))
        val request = geminiRequest("Por quê?", "privado", prior, shareHistory = false)
        check("privado" !in request.getJSONArray("contents").toString())
        check("geral" in request.toString() && !request.has("tools"))
        check(request.optJSONObject("generationConfig")?.has("responseSchema") != true)
    }

    @Test fun searchIsOptionalAndDoesNotImplyResults() {
        val request = geminiRequest("Estudos?", "", web = true, shareHistory = false)
        check(request.getJSONArray("tools").getJSONObject(0).has("googleSearch"))
        val json = JSONObject("""{"candidates":[{"content":{"parts":[{"thought":true,"text":"hidden"},{"text":"A\n\nB"}]}}]}""")
        val result = parseAnswer("?", json, true)
        check(result.answer == "A\n\nB" && result.search?.used == false)
    }

    @Test fun sourcesAreUniqueAndHttpsOnly() {
        val json = JSONObject("""{"candidates":[{"content":{"parts":[{"text":"A"}]},
            "groundingMetadata":{"groundingChunks":[{"web":{"uri":"https://example.org"}},
            {"web":{"uri":"https://example.org"}},{"web":{"uri":"javascript:alert(1)"}}]}}]}""")
        val evidence = requireNotNull(parseAnswer("?", json, true).search)
        check(evidence.used && evidence.sources.single().title == "example.org")
    }
}
