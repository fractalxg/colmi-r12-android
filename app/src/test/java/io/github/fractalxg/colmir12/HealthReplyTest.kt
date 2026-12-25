package io.github.fractalxg.colmir12

import org.junit.Test

class HealthReplyTest {
    @Test fun requestsThreeRequiredSections() {
        val config = geminiRequest("Como variou?", "Pulso médio 85,19 bpm").getJSONObject("generationConfig")
        check(config.getString("responseMimeType") == "application/json")
        val required = config.getJSONObject("responseSchema").getJSONArray("required")
        check((0 until required.length()).map { required.getString(it) } == listOf("resumo", "significado", "sugestao"))
    }

    @Test fun keepsParagraphsInReadingOrderForFollowUps() {
        val reply = parseHealthReply("""{"sugestao":"Compare dias parecidos.","resumo":" 85,19 bpm ","significado":"Sua média subiu um pouco."}""")
        check(reply.asText() == "85,19 bpm\n\nSua média subiu um pouco.\n\nCompare dias parecidos.")
    }

    @Test fun neverDisplaysBrokenJsonOrEmptySuggestions() {
        for (raw in listOf("{", """{"resumo":"A","significado":"B"}""", """{"resumo":"A","significado":"B","sugestao":" "}""")) {
            check(runCatching { parseHealthReply(raw) }.exceptionOrNull() is AssistantError)
        }
    }
}
