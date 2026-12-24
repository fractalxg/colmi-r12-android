package io.github.fractalxg.colmir12

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import kotlinx.coroutines.*

@Composable
internal fun HistoryAssistant(ring: String?, close: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current.applicationContext
    val vault = remember { GeminiKey(context) }
    val scope = rememberCoroutineScope()
    var saved by remember { mutableStateOf(vault.saved) }
    var edit by remember { mutableStateOf(!saved) }
    var secret by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var days by remember { mutableIntStateOf(7) }
    var topic by remember { mutableStateOf(Topic.ALL) }
    var question by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var answer by remember { mutableStateOf("") }
    var consent by remember(days, topic, question) { mutableStateOf(false) }
    val scroll = rememberScrollState()
    val digest by key(days, topic) {
        produceState<String?>(null) {
            value = if (ring == null) "" else withContext(Dispatchers.IO) {
                RingArchive(context).use { db ->
                    historyDigest(days, topic, LocalDate.now()) { metric, date -> db.read(ring, metric, date, date) }
                }
            }
        }
    }
    fun changeKey(remove: Boolean) {
        busy = true
        error = ""
        val input = secret
        scope.launch {
            try {
                withContext(Dispatchers.IO) { if (remove) vault.remove() else vault.save(input) }
                secret = ""
                saved = !remove
                edit = remove
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error = "Não foi possível alterar a chave neste aparelho."
            } finally { busy = false }
        }
    }
    fun send() {
        val preview = digest ?: return
        val prompt = question.trim()
        busy = true
        answer = ""
        scope.launch {
            try {
                answer = withContext(Dispatchers.IO) { askGemini(vault.read(), prompt, preview) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                answer = "Não foi possível consultar o Gemini. Confira a conexão e a chave."
            } finally {
                busy = false
                consent = false
            }
            delay(100)
            scroll.animateScrollTo(scroll.maxValue)
        }
    }
    AlertDialog(onDismissRequest = close,
        properties = androidx.compose.ui.window.DialogProperties(
            securePolicy = if (secret.isEmpty()) androidx.compose.ui.window.SecureFlagPolicy.Inherit
                else androidx.compose.ui.window.SecureFlagPolicy.SecureOn),
        title = { Text("Perguntar ao histórico") }, text = {
        Column(Modifier.fillMaxWidth().verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Google Gemini · Flash-Lite", color = MaterialTheme.colorScheme.primary)
            if (edit) {
                OutlinedTextField(secret, { secret = it }, enabled = !busy, singleLine = true,
                    label = { Text("Chave da Gemini API") }, visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                Text("Chave pessoal cifrada neste aparelho. Você pode adicioná-la depois.")
                Row {
                    TextButton({ changeKey(false) }, enabled = !busy && secret.isNotBlank()) { Text("Salvar chave") }
                    if (saved) TextButton({ changeKey(true) }, enabled = !busy) { Text("Remover") }
                }
                if (saved) TextButton({ edit = false; secret = "" }, enabled = !busy) { Text("Manter chave atual") }
                if (error.isNotEmpty()) Text(error)
            } else TextButton({ edit = true }, enabled = !busy) { Text("Gerenciar chave") }
            HorizontalDivider()
            Text("Período até hoje")
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (n in listOf(1, 7, 14, 30)) FilterChip(days == n, { days = n; answer = "" },
                    { Text(if (n == 1) "Hoje" else "$n d") }, enabled = !busy)
            }
            Text("Dados do anel selecionado")
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (item in Topic.entries) FilterChip(topic == item, { topic = item; answer = "" },
                    { Text(item.label) }, enabled = !busy)
            }
            val preview = digest
            when {
                ring == null -> Text("Selecione o anel na tela inicial para consultar seus dados.")
                preview == null -> Text("Preparando resumo…")
                preview.isBlank() -> Text("Sem registros neste período. Faça um check-up ou sincronize o histórico.")
                else -> {
                    Text("Prévia · ${preview.lines().size} dia(s) com registros", style = MaterialTheme.typography.titleSmall)
                    Text(preview, Modifier.heightIn(max = 145.dp).verticalScroll(rememberScrollState()),
                        style = MaterialTheme.typography.bodySmall)
                }
            }
            OutlinedTextField(question, { question = it.take(600); answer = "" }, enabled = !busy,
                label = { Text("Sua pergunta") }, minLines = 2, maxLines = 5,
                placeholder = { Text("Quais padrões aparecem nesses dias?") })
            TextButton({ question = "Compare os dias com registros e destaque tendências e lacunas."; answer = "" },
                enabled = !busy) { Text("Usar pergunta sugerida") }
            Text("A pergunta e a prévia serão enviadas ao Google. Use uma conta com faturamento ativo para dados sensíveis. A API pode gerar custos.")
            Row {
                Checkbox(consent, { consent = it }, enabled = !busy)
                Text("Autorizo enviar estes dados ao Gemini.", Modifier.padding(top = 8.dp))
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (answer.isNotBlank()) {
                HorizontalDivider()
                Text("Gemini", style = MaterialTheme.typography.titleMedium)
                SelectionContainer { Text(answer) }
                Text("A IA pode errar. Não use a resposta como orientação médica.")
            }
        }
    }, dismissButton = { TextButton(onClick = close) { Text("Fechar") } },
        confirmButton = {
            Button(onClick = { send() }, enabled = saved && !edit && !busy && consent &&
                question.isNotBlank() && !digest.isNullOrBlank()) { Text("Enviar") }
        })
}
