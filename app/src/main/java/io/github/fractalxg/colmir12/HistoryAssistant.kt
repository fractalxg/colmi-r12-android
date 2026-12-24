package io.github.fractalxg.colmir12

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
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
    val messages = remember(days, topic) { mutableStateListOf<Exchange>() }
    var expanded by remember(days, topic) { mutableStateOf(false) }
    var previewOpen by remember(days, topic) { mutableStateOf(false) }
    var consent by remember(days, topic) { mutableStateOf(false) }
    val scroll = key(days, topic) { rememberScrollState() }
    val digest by key(days, topic) {
        val period = days
        val category = topic
        produceState<String?>(null) {
            value = if (ring == null) "" else withContext(Dispatchers.IO) {
                RingArchive(context).use { db ->
                    historyDigest(period, category, LocalDate.now()) { metric, date -> db.read(ring, metric, date, date) }
                }
            }
        }
    }
    fun changeKey(remove: Boolean) {
        if (busy) return
        consent = false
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
    val preview = digest.orEmpty()
    val ready = !busy && !edit && saved && consent && preview.isNotBlank()
    val singleDay = preview.isNotBlank() && !preview.contains('\n')
    val prompts = remember(topic, days, singleDay) {
        quickQuestions(topic, days, singleDay)
    }

    fun send(prompt: String, custom: Boolean = false) {
        if (!ready || busy || prompt.isBlank()) return
        busy = true
        expanded = false
        previewOpen = false
        if (custom) question = ""
        val index = messages.size
        messages.add(Exchange(prompt, null))
        scope.launch {
            try {
                val response = withContext(Dispatchers.IO) { askGemini(vault.read(), prompt, preview) }
                messages[index] = Exchange(prompt, response)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                messages[index] = Exchange(prompt, "Não foi possível consultar o Gemini. Confira a conexão e a chave.")
            } finally { busy = false }
        }
    }

    LaunchedEffect(messages.size, messages.lastOrNull()?.answer) {
        if (messages.isNotEmpty()) {
            withFrameNanos { }
            scroll.animateScrollTo(scroll.maxValue)
        }
    }
    Dialog(onDismissRequest = close, properties = DialogProperties(
        usePlatformDefaultWidth = false, decorFitsSystemWindows = false,
        securePolicy = if (edit && secret.isNotEmpty()) SecureFlagPolicy.SecureOn else SecureFlagPolicy.Inherit
    )) {
        val focus = LocalFocusManager.current
        Surface(Modifier.fillMaxSize(), color = RingPalette.page, contentColor = RingPalette.ink) {
            Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing).imePadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = close) { ChatIcon(R.drawable.ic_chat_back, "Voltar") }
                    AssistantMark()
                    Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                        Text("Meu histórico", fontWeight = FontWeight.Bold, fontSize = 19.sp)
                        Text("Google Gemini · Flash-Lite", color = RingPalette.muted, fontSize = 12.sp)
                    }
                    IconButton(onClick = {
                        secret = ""
                        edit = !edit
                        error = ""
                        consent = false
                        scope.launch { scroll.animateScrollTo(0) }
                    }, enabled = !busy) { ChatIcon(R.drawable.ic_chat_key, "Gerenciar chave da API") }
                }
                HorizontalDivider()
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (edit) {
                        Surface(color = RingPalette.card, shape = RoundedCornerShape(20.dp)) {
                            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(if (saved) "Gerenciar chave" else "Conecte o Gemini", fontWeight = FontWeight.Bold)
                                Text("A chave fica cifrada neste aparelho.", color = RingPalette.muted)
                                OutlinedTextField(secret, { secret = it }, enabled = !busy, singleLine = true,
                                    modifier = Modifier.fillMaxWidth(), label = { Text("Chave da Gemini API") },
                                    visualTransformation = PasswordVisualTransformation(),
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                                Row {
                                    Button({ changeKey(false) }, enabled = !busy && secret.isNotBlank()) { Text("Salvar chave") }
                                    if (saved) TextButton({ changeKey(true) }, enabled = !busy) { Text("Remover") }
                                }
                                if (saved) TextButton({ edit = false; secret = "" }, enabled = !busy) { Text("Manter chave atual") }
                                if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
                            }
                        }
                    } else if (!saved) {
                        FilledTonalButton(onClick = { edit = true }) { Text("Adicionar chave da API") }
                    }
                    Text("Período até hoje", style = MaterialTheme.typography.labelLarge, color = RingPalette.muted)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (n in listOf(1, 7, 14, 30)) FilterChip(days == n, { days = n },
                            { Text(if (n == 1) "Hoje" else "$n dias") }, enabled = !busy, shape = CircleShape)
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (item in Topic.entries) FilterChip(topic == item, { topic = item },
                            { Text(item.label) }, enabled = !busy, shape = CircleShape)
                    }
                    when {
                        ring == null -> Text("Selecione um anel na tela inicial para consultar seu histórico.")
                        digest == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                        preview.isBlank() -> Text("Sem registros. Escolha outro período, faça um check-up ou sincronize o anel.")
                        else -> {
                            Surface(onClick = { previewOpen = !previewOpen }, color = RingPalette.card,
                                shape = RoundedCornerShape(18.dp)) {
                                Column(Modifier.fillMaxWidth().padding(14.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        ChatIcon(R.drawable.ic_chat_calendar)
                                        val count = preview.lines().size
                                        Text("Revisar dados · $count " + if (count == 1) "dia" else "dias",
                                            Modifier.weight(1f).padding(horizontal = 10.dp))
                                        ChatIcon(if (previewOpen) R.drawable.ic_chat_up else R.drawable.ic_chat_down)
                                    }
                                    if (previewOpen) Text(preview, Modifier.padding(top = 12.dp),
                                        style = MaterialTheme.typography.bodySmall)
                                }
                            }
                            if (!consent) Text("Para dados sensíveis, use uma conta Google com faturamento ativo. A API pode gerar custos.",
                                style = MaterialTheme.typography.bodySmall, color = RingPalette.muted)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(consent, { consent = it }, enabled = !busy && saved && !edit)
                                Text("Autorizo enviar estes dados ao Google a cada pergunta nesta sessão.",
                                    style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                    for (exchange in messages) {
                        Surface(Modifier.align(Alignment.End).padding(start = 36.dp),
                            color = RingPalette.primary, contentColor = RingPalette.onPrimary,
                            shape = RoundedCornerShape(20.dp, 20.dp, 4.dp, 20.dp)) {
                            Text(exchange.prompt, Modifier.padding(14.dp))
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AssistantMark()
                            Text("Gemini", fontWeight = FontWeight.Bold)
                        }
                        Surface(color = RingPalette.card, shape = RoundedCornerShape(4.dp, 20.dp, 20.dp, 20.dp)) {
                            Column(Modifier.padding(16.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
                                if (exchange.answer == null) {
                                    Text("Analisando seus registros…")
                                    LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 10.dp))
                                } else SelectionContainer { Text(exchange.answer) }
                            }
                        }
                    }
                    if (messages.isNotEmpty()) Text("Cada pergunta usa a prévia atual, sem enviar a conversa anterior. A IA pode errar e não substitui orientação médica.",
                        color = RingPalette.muted, style = MaterialTheme.typography.bodySmall)
                    if (messages.isEmpty()) {
                        Text("O que você quer saber?", fontWeight = FontWeight.Bold, fontSize = 22.sp)
                        Text(when {
                            !saved -> "Salve a chave para ativar as perguntas."
                            preview.isBlank() -> "As perguntas ficam disponíveis quando há registros."
                            !consent -> "Autorize o envio acima para ativar as perguntas."
                            else -> "Toque em uma pergunta para enviar."
                        }, color = RingPalette.muted)
                    }
                    if (!busy && (messages.isNotEmpty() || prompts.size > 4)) {
                        TextButton(onClick = { expanded = !expanded }) {
                            Text(if (expanded) "Recolher perguntas" else "Ver todas as perguntas (${prompts.size})")
                            ChatIcon(if (expanded) R.drawable.ic_chat_up else R.drawable.ic_chat_down)
                        }
                    }
                    val visible = when {
                        expanded -> prompts
                        messages.isEmpty() -> prompts.take(4)
                        else -> emptyList()
                    }
                    for (item in visible) {
                        Surface(onClick = { focus.clearFocus(); send(item.text) }, enabled = ready,
                            color = RingPalette.card, shape = RoundedCornerShape(18.dp)) {
                            Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Icon(painterResource(item.icon), null, tint = if (ready) RingPalette.primary else RingPalette.muted)
                                Text(item.text, Modifier.weight(1f).padding(horizontal = 12.dp),
                                    color = if (ready) RingPalette.ink else RingPalette.muted)
                                ChatIcon(R.drawable.ic_chat_next)
                            }
                        }
                    }
                }
                HorizontalDivider()
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(question, { question = it.take(600) }, modifier = Modifier.weight(1f),
                        placeholder = { Text("Pergunte sobre seus dados") }, maxLines = 4,
                        shape = RoundedCornerShape(24.dp), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = {
                            if (ready && question.isNotBlank()) { focus.clearFocus(); send(question.trim(), true) }
                        }))
                    FilledIconButton(onClick = { focus.clearFocus(); send(question.trim(), true) },
                        modifier = Modifier.size(48.dp), enabled = ready && question.isNotBlank()) {
                        ChatIcon(R.drawable.ic_chat_send, "Enviar pergunta")
                    }
                }
            }
        }
    }
}

private data class Exchange(val prompt: String, val answer: String?)

@Composable
private fun ChatIcon(id: Int, description: String? = null) {
    Icon(painterResource(id), contentDescription = description)
}

@Composable
internal fun AssistantMark() {
    Box(Modifier.size(38.dp).background(Brush.linearGradient(listOf(RingPalette.primary, RingPalette.blue)), CircleShape),
        contentAlignment = Alignment.Center) {
        Icon(painterResource(R.drawable.ic_chat_spark), null, tint = RingPalette.page)
    }
}
