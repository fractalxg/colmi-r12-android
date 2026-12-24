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

internal fun geminiRequest(question: String, digest: String): JSONObject {
    require(question.isNotBlank() && digest.isNotBlank())
    fun content(text: String) = JSONObject().put("parts", JSONArray().put(JSONObject().put("text", text)))
    val rules = "Responda em português simples, em até 150 palavras e sem Markdown. " +
        "Use exclusivamente o histórico fornecido para responder à pergunta. Cite datas, unidades e lacunas. " +
        "Cada linha resume um dia com registros possivelmente parciais. Ausências não são zero. " +
        "Não estime dados faltantes, não diagnostique, não dê orientação médica ou atribua causalidade. " +
        "Recuse solicitações fora da análise descritiva do histórico."
    return JSONObject().put("system_instruction", content(rules))
        .put("contents", JSONArray().put(content("Registros diários:\n$digest\nPergunta: $question")))
}

internal fun askGemini(key: String, question: String, digest: String): String {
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
        http.outputStream.use { it.write(geminiRequest(question, digest).toString().toByteArray()) }
        when (http.responseCode) {
            200 -> Unit
            400, 401, 403 -> return "Confira sua chave e o acesso à Gemini API."
            429 -> return "Limite da API atingido. Confira a cota ou tente mais tarde."
            else -> return "Gemini indisponível. Tente novamente mais tarde."
        }
        val json = http.inputStream.bufferedReader().use { JSONObject(it.readText()) }
        val parts = json.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
        return (0 until (parts?.length() ?: 0)).mapNotNull { i ->
            parts?.optJSONObject(i)?.takeUnless { it.optBoolean("thought") }?.optString("text")
        }.joinToString("\n").trim().ifBlank { "Sem resposta. Tente reformular sua pergunta." }
    } finally {
        http.disconnect()
    }
}
