package io.github.fractalxg.colmir12

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.net.URL
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.net.ssl.HttpsURLConnection
import org.json.JSONArray
import org.json.JSONObject

private const val ALIAS = "colmi.gemini"
private const val STORE = "AndroidKeyStore"

internal class GeminiKey(context: Context) {
    private val prefs = context.getSharedPreferences(ALIAS, Context.MODE_PRIVATE)
    val saved get() = prefs.contains("secret")
    private fun store() = KeyStore.getInstance(STORE).apply { load(null) }

    fun save(value: String) {
        val key = store().getKey(ALIAS, null) ?: KeyGenerator.getInstance("AES", STORE).apply {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val sealed = cipher.iv + cipher.doFinal(value.trim().toByteArray())
        check(prefs.edit().putString("secret", Base64.encodeToString(sealed, Base64.NO_WRAP)).commit())
    }

    fun read(): String {
        val data = Base64.decode(checkNotNull(prefs.getString("secret", null)), Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, store().getKey(ALIAS, null) as SecretKey, GCMParameterSpec(128, data, 0, 12))
        return cipher.doFinal(data, 12, data.size - 12).decodeToString()
    }

    fun remove() {
        store().deleteEntry(ALIAS)
        check(prefs.edit().clear().commit())
    }
}

internal const val MEMORY_LIMIT = 4
internal data class Exchange(
    val prompt: String, val answer: String?, val failed: Boolean = false,
    val sections: HealthReply? = null
)

internal data class HealthReply(val summary: String, val meaning: String, val suggestion: String) {
    fun asText() = listOf(summary, meaning, suggestion).joinToString("\n\n")
}

private val replyFields = listOf("resumo", "significado", "sugestao")

private fun replyConfig(): JSONObject {
    val properties = JSONObject()
    for (field in replyFields) properties.put(field, JSONObject().put("type", "STRING"))
    val schema = JSONObject().put("type", "OBJECT")
        .put("properties", properties).put("required", JSONArray(replyFields))
    return JSONObject().put("responseMimeType", "application/json").put("responseSchema", schema)
}

internal fun parseHealthReply(raw: String): HealthReply {
    val json = try {
        JSONObject(raw)
    } catch (_: org.json.JSONException) {
        throw AssistantError("A resposta veio incompleta. Tente novamente.")
    }
    val (summary, meaning, suggestion) = replyFields.map { field ->
        (json.opt(field) as? String)?.trim()?.takeIf { it.isNotBlank() }
            ?: throw AssistantError("A resposta veio incompleta. Tente novamente.")
    }
    return HealthReply(summary, meaning, suggestion)
}

internal class AssistantError(message: String) : Exception(message)

internal fun geminiRequest(question: String, digest: String, memory: List<Exchange> = emptyList()): JSONObject {
    require(question.isNotBlank() && digest.isNotBlank())
    fun content(text: String) = JSONObject().put("parts", JSONArray().put(JSONObject().put("text", text)))
    val rules = """
        Responda em português do Brasil, em até 120 palavras no total. Fale com a pessoa usando você,
        com clareza e acolhimento. Escreva três parágrafos curtos, sem títulos, listas ou Markdown.
        resumo: responda diretamente à pergunta em uma ou duas frases. Preserve datas, unidades e precisão.
        Escolha os números mais úteis e evite despejar estatísticas secundárias.
        significado: explique em linguagem cotidiana o que mudou para a pessoa, sem repetir a tabela.
        Se houver uma associação relevante, descreva o que variou junto e deixe claro o que ainda não dá
        para concluir. Não invente motivos ou hábitos, não atribua causa e não trate a referência pessoal
        como limite clínico. Não confunda pulso médio com pulso em repouso nem check-up com média diária.
        sugestao: termine com uma ação simples, específica e opcional, em tom de conversa, para observar
        o padrão ou melhorar a comparação. Exemplo de tom: “Que tal comparar os registros de dias com
        rotinas parecidas?” Adapte à pergunta. Evite julgamentos, alarmismo e tranquilização sem base.
        Use apenas as medições e estatísticas fornecidas. A conversa anterior só contextualiza a pergunta.
        A diferença é a média atual menos o valor comparado. Correlação não prova causa ou significância.
        Considere dias parciais e lacunas. Nunca preencha ausências com zero ou estimativas. Se faltarem
        dados, explique o que falta e como obter registros úteis, sem forçar uma interpretação.
        Não diagnostique, prescreva nem dê orientação médica. Para pedidos fora da análise do histórico,
        explique o limite e sugira uma pergunta que os dados possam responder.
    """.trimIndent()
    val turns = JSONArray()
    for (turn in memory.filter { !it.failed && !it.answer.isNullOrBlank() }.takeLast(MEMORY_LIMIT)) {
        turns.put(content(turn.prompt).put("role", "user"))
        turns.put(content(requireNotNull(turn.answer)).put("role", "model"))
    }
    turns.put(content("Registros diários:\n$digest\nPergunta: $question").put("role", "user"))
    return JSONObject().put("system_instruction", content(rules)).put("contents", turns)
        .put("generationConfig", replyConfig())
}

internal fun askGemini(key: String, question: String, digest: String, memory: List<Exchange>): HealthReply {
    val endpoint = "https://generativelanguage.googleapis.com/v1beta/models/gemini-3.1-flash-lite:generateContent"
    val http = URL(endpoint).openConnection() as HttpsURLConnection
    try {
        http.instanceFollowRedirects = false
        http.connectTimeout = 12000
        http.readTimeout = 45000
        http.requestMethod = "POST"
        http.doOutput = true
        http.setRequestProperty("Content-Type", "application/json; charset=utf-8")
        http.setRequestProperty("x-goog-api-key", key)
        http.outputStream.use { it.write(geminiRequest(question, digest, memory).toString().toByteArray()) }
        when (http.responseCode) {
            200 -> Unit
            400, 401, 403 -> throw AssistantError("Confira sua chave e o acesso à API.")
            429 -> throw AssistantError("Limite da API atingido. Confira a cota ou tente mais tarde.")
            else -> throw AssistantError("Assistente indisponível. Tente novamente mais tarde.")
        }
        val json = http.inputStream.bufferedReader().use { JSONObject(it.readText()) }
        val parts = json.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
        val raw = (0 until (parts?.length() ?: 0)).mapNotNull { i ->
            parts?.optJSONObject(i)?.takeUnless { it.optBoolean("thought") }?.optString("text")
        }.joinToString("").trim().ifBlank { throw AssistantError("Sem resposta. Tente reformular sua pergunta.") }
        return parseHealthReply(raw)
    } finally {
        http.disconnect()
    }
}
