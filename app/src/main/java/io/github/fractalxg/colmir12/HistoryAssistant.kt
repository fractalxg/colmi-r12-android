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
    var includeStats by remember { mutableStateOf(true) }
    var web by remember { mutableStateOf(false) }
    var shareHistory by remember { mutableStateOf(false) }
    var exploreLocal by remember { mutableStateOf(false) }
    val messages = remember(days, topic, includeStats, web, shareHistory) { mutableStateListOf<Exchange>() }
    var expanded by remember(days, topic) { mutableStateOf(false) }
    var statsOpen by remember(days, topic) { mutableStateOf(false) }
    var previewOpen by remember(days, topic) { mutableStateOf(false) }
    var consent by remember(days, topic, includeStats, web, shareHistory) { mutableStateOf(false) }
    val scroll = key(days, topic) { rememberScrollState() }
    val analysis by key(days, topic) {
        val period = days
        val category = topic
        produceState<Analysis?>(null) {
            value = if (ring == null) Analysis("", "", 0) else withContext(Dispatchers.IO) {
                RingArchive(context).use { db ->
                    val job = currentCoroutineContext()
                    analyzeHistory(period, category, LocalDate.now()) { metric, date ->
                        job.ensureActive()
                        db.read(ring, metric, date, date)
                    }
                }
            }
        }
    }
    fun changeKey(remove: Boolean) {
        if (busy) return
        consent = false
        messages.clear()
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
    val preview = analysis?.preview(includeStats).orEmpty()
    val ready = !busy && !edit && saved && consent && (!shareHistory || preview.isNotBlank())
    val singleDay = analysis?.count == 1
    val prompts = remember(topic, days, singleDay, includeStats, web, shareHistory) {
        buildList {
            if (!shareHistory) {
                add(QuickQuestion(R.drawable.ic_chat_sleep, "O que os estudos mostram sobre cafeína à tarde e sono?"))
                add(QuickQuestion(R.drawable.ic_chat_pulse, "O que pode alterar a HRV mesmo sem mudanças no treino?"))
                add(QuickQuestion(R.drawable.ic_chat_trend, "Como distinguir uma mudança real de uma variação do sensor?"))
                return@buildList
            }
            add(QuickQuestion(R.drawable.ic_chat_trend, "Que padrão pouco óbvio aparece aqui? Procure também um contraexemplo."))
            if (web) add(QuickQuestion(R.drawable.ic_chat_calendar, "O que pesquisas científicas ajudam a explicar sobre o que mudou neste período?"))
            if (days >= 7 && !singleDay) {
                add(QuickQuestion(R.drawable.ic_chat_steps, "O que muda entre dias de semana e fins de semana?"))
                if (topic == Topic.ALL || topic == Topic.ROUTINE)
                    add(QuickQuestion(R.drawable.ic_chat_sleep, "Depois dos dias em que caminhei mais, dormi mais ou menos?"))
            }
            if (includeStats) {
                add(QuickQuestion(R.drawable.ic_chat_calendar, "Como as médias se comparam ao período anterior?"))
                add(QuickQuestion(R.drawable.ic_chat_pulse, "Como estou em relação à minha referência pessoal?"))
                if (days >= 3 && !singleDay) add(QuickQuestion(R.drawable.ic_chat_trend, "Que tendências aparecem nas medições?"))
                if (days >= 5 && !singleDay) add(QuickQuestion(R.drawable.ic_chat_steps, "Que correlações aparecem e quais são as limitações?"))
            }
            addAll(quickQuestions(topic, days, singleDay))
        }
    }

    fun send(prompt: String, custom: Boolean = false) {
        if (!ready || busy || prompt.isBlank()) return
        busy = true
        expanded = false
        previewOpen = false
        statsOpen = false
        if (custom) question = ""
        val memory = messages.toList()
        val index = messages.size
        messages.add(Exchange(prompt, null))
        scope.launch {
            try {
                val response = withContext(Dispatchers.IO) { askGemini(vault.read(), prompt, if (shareHistory) preview else "", memory, web, shareHistory) }
                messages[index] = response
            } catch (e: CancellationException) {
                throw e
            } catch (failure: Exception) {
                val reason = (failure as? AssistantError)?.message ?: "Não foi possível consultar o assistente. Confira a conexão e a chave."
                messages[index] = Exchange(prompt, reason, failed = true)
            } finally { busy = false }
        }
    }

    LaunchedEffect(messages.size) {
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
                        Text("Assistente de saúde", color = RingPalette.muted, fontSize = 12.sp)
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
                                Text(if (saved) "Gerenciar chave" else "Configurar assistente", fontWeight = FontWeight.Bold)
                                Text("A chave fica cifrada neste aparelho.", color = RingPalette.muted)
                                OutlinedTextField(secret, { secret = it }, enabled = !busy, singleLine = true,
                                    modifier = Modifier.fillMaxWidth(), label = { Text("Chave da API") },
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
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Pesquisar na web", Modifier.weight(1f), fontWeight = FontWeight.Bold)
                        Switch(web, { web = it }, enabled = !busy)
                    }
                    if (web) Text("O Google pode pesquisar quando necessário e guardar a pergunta, o contexto e a resposta por 30 dias. A busca pode gerar custos. Desative o histórico para pesquisar sem enviar medições.",
                        style = MaterialTheme.typography.bodySmall, color = RingPalette.muted)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Incluir histórico do anel", Modifier.weight(1f), fontWeight = FontWeight.Bold)
                        Switch(shareHistory, { shareHistory = it }, enabled = !busy && ring != null)
                    }
                    if (messages.isNotEmpty()) Text("Mudar as opções de envio ou os filtros reinicia a conversa.",
                        style = MaterialTheme.typography.bodySmall, color = RingPalette.muted)
                    Text("Na API gratuita, use perguntas gerais e evite dados pessoais ou de saúde. A busca exige faturamento. Para enviar o histórico, confira os termos do seu plano.",
                        style = MaterialTheme.typography.bodySmall, color = RingPalette.muted)
                    if (!shareHistory && ring != null) {
                        TextButton(onClick = { exploreLocal = !exploreLocal }) {
                            Text(if (exploreLocal) "Ocultar análise local" else "Ver análise local sem enviar")
                        }
                    }
                    if (shareHistory || exploreLocal) {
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
                            analysis == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                            preview.isBlank() -> Text("Sem registros. Escolha outro período, faça um check-up ou sincronize o anel.")
                            else -> {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text("Análise pessoal", fontWeight = FontWeight.Bold)
                                        Text("Incluir comparação, referência dos 30 dias anteriores e estatísticas locais.",
                                            style = MaterialTheme.typography.bodySmall, color = RingPalette.muted)
                                    }
                                    Switch(checked = includeStats, onCheckedChange = { includeStats = it }, enabled = !busy)
                                }
                                if (includeStats) {
                                    Surface(onClick = { statsOpen = !statsOpen }, color = RingPalette.tint,
                                        shape = RoundedCornerShape(18.dp)) {
                                        Column(Modifier.fillMaxWidth().padding(14.dp)) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                ChatIcon(R.drawable.ic_chat_trend)
                                                Text("Comparações e tendências", Modifier.weight(1f).padding(horizontal = 10.dp),
                                                    color = RingPalette.primary, fontWeight = FontWeight.Bold)
                                                ChatIcon(if (statsOpen) R.drawable.ic_chat_up else R.drawable.ic_chat_down)
                                            }
                                            if (statsOpen) SelectionContainer {
                                                Text(analysis?.statistics.orEmpty(), Modifier.padding(top = 12.dp),
                                                    style = MaterialTheme.typography.bodyMedium)
                                            }
                                        }
                                    }
                                }
                                Surface(onClick = { previewOpen = !previewOpen }, color = RingPalette.card,
                                    shape = RoundedCornerShape(18.dp)) {
                                    Column(Modifier.fillMaxWidth().padding(14.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            ChatIcon(R.drawable.ic_chat_calendar)
                                            val count = analysis?.count ?: 0
                                            Text("Revisar dados · $count " + if (count == 1) "dia" else "dias",
                                                Modifier.weight(1f).padding(horizontal = 10.dp))
                                            ChatIcon(if (previewOpen) R.drawable.ic_chat_up else R.drawable.ic_chat_down)
                                        }
                                        if (previewOpen) Text(analysis?.daily.orEmpty(), Modifier.padding(top = 12.dp),
                                            style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }
                    }
                    if (!consent) Text("Para dados sensíveis, use uma conta Google com faturamento ativo. A API pode gerar custos.",
                        style = MaterialTheme.typography.bodySmall, color = RingPalette.muted)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(consent, { consent = it }, enabled = !busy && saved && !edit && (!shareHistory || preview.isNotBlank()))
                        Text("Autorizo o envio ao Google da pergunta e do contexto recente" +
                            (if (shareHistory) ", incluindo os dados selecionados" else ", sem anexar o histórico do anel") +
                            (if (web) ", com pesquisa na web." else "."),
                            style = MaterialTheme.typography.bodyMedium)
                    }
                    for (exchange in messages) {
                        Surface(Modifier.align(Alignment.End).padding(start = 36.dp),
                            color = RingPalette.primary, contentColor = RingPalette.onPrimary,
                            shape = RoundedCornerShape(20.dp, 20.dp, 4.dp, 20.dp)) {
                            Text(exchange.prompt, Modifier.padding(14.dp))
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AssistantMark()
                            Text("Assistente", fontWeight = FontWeight.Bold)
                        }
                        Surface(color = RingPalette.card, shape = RoundedCornerShape(4.dp, 20.dp, 20.dp, 20.dp)) {
                            Column(Modifier.padding(16.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
                                if (exchange.answer == null) {
                                    Text(if (web) "Consultando o assistente com acesso à web…" else "Preparando resposta…")
                                    LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 10.dp))
                                } else {
                                    SelectionContainer {
                                        Text(exchange.answer, style = MaterialTheme.typography.bodyLarge, lineHeight = 25.sp)
                                    }
                                    exchange.search?.let { SearchSources(it) }
                                }
                            }
                        }
                    }
                    if (messages.isNotEmpty()) {
                        Text("Memória das últimas $MEMORY_LIMIT interações. A IA pode errar e não substitui orientação médica.",
                            color = RingPalette.muted, style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = {
                            messages.clear()
                            consent = false
                            question = ""
                            scope.launch { scroll.scrollTo(0) }
                        }, enabled = !busy) { Text("Limpar conversa") }
                    }
                    if (messages.isEmpty()) {
                        Text("O que você quer saber?", fontWeight = FontWeight.Bold, fontSize = 22.sp)
                        Text(when {
                            !saved -> "Salve a chave para ativar as perguntas."
                            shareHistory && preview.isBlank() -> "As perguntas ficam disponíveis quando há registros."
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
                        placeholder = { Text("Pergunte ou conte algo da sua rotina") }, maxLines = 4,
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
