package io.github.fractalxg.colmir12

import android.app.Activity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

internal data class HomeState(
    val ring: String?, val pulse: Int?, val oxygen: Int?, val stage: Reading?, val action: PanelAction
)

internal data class PanelAction(val title: String, val enabled: Boolean, val run: () -> Unit)
internal data class PanelMetric(val title: String, val value: String, val action: PanelAction, val secondary: PanelAction?, val sleep: SleepChartData? = null, val chart: ReadingChartData? = null)
internal data class PanelSection(val title: String, val metrics: List<PanelMetric>)

internal sealed interface PanelDialog {
    data class Choice(val title: String, val options: List<String>, val choose: (Int) -> Unit) : PanelDialog
    data class History(val title: String, val body: String, val points: Map<Int, Int>, val lastSlot: Int, val sleep: List<SleepChartData> = emptyList(), val chart: ReadingChartData? = null) : PanelDialog
}

@Composable
internal fun RingPanel(
    status: String,
    battery: String?,
    hasRing: Boolean,
    sections: List<PanelSection>,
    devices: List<PanelAction>,
    discover: PanelAction,
    sync: PanelAction,
    background: PanelAction,
    stop: PanelAction?,
    updates: UpdateControls,
    dialog: PanelDialog?,
    motionLab: MotionLab,
    startMotion: PanelAction,
    onDismiss: () -> Unit,
    initialSection: String? = null,
    initiallyShowAppearance: Boolean = false,
    initialMetric: String? = null,
    home: HomeState? = null,
    initiallyAsk: Boolean = false
) {
    val context = LocalContext.current
    val appearance = remember(context) { RingAppearance(context) }
    var palette by remember(appearance) { mutableStateOf(appearance.palette) }
    var mini by remember(appearance) { mutableStateOf(appearance.miniMetric) }
    var ask by rememberSaveable { mutableStateOf(initiallyAsk) }
    var settingsOpen by rememberSaveable { mutableStateOf(initiallyShowAppearance) }
    var sectionTitle by rememberSaveable { mutableStateOf(initialSection ?: sections.firstOrNull()?.title) }
    val area = RingArea.entries.firstOrNull { it.sections.any { title -> title == sectionTitle } } ?: RingArea.HEALTH
    val section = sections.find { it.title == sectionTitle } ?: sections.firstOrNull()
    LaunchedEffect(section?.title) {
        if (section?.title != "Gestos e toque") motionLab.touchEnabled = false
    }
    val view = LocalView.current
    DisposableEffect(palette, view) {
        val window = (context as? Activity)?.window
        if (window != null) {
            val bars = WindowCompat.getInsetsController(window, view)
            bars.isAppearanceLightStatusBars = !palette.dark
            bars.isAppearanceLightNavigationBars = !palette.dark
        }
        onDispose {}
    }
    MaterialTheme(colorScheme = remember(palette) { palette.scheme() }) {
        Surface(color = palette.page, modifier = Modifier.fillMaxSize()) {
            val sectionIndex = 4 + devices.size + (if (stop == null) 0 else 1)
            val metricIndex = section?.metrics?.indexOfFirst { it.title == initialMetric } ?: -1
            val initialIndex = when {
                initialSection == null -> 0
                initialMetric == "accelerometer-live" -> sectionIndex + 1 + (section?.metrics?.size ?: 0)
                metricIndex >= 0 -> sectionIndex + 1 + metricIndex
                else -> sectionIndex
            }
            LazyColumn(
                state = rememberLazyListState(initialIndex),
                modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Meu anel", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold, letterSpacing = (-1).sp)
                        if (battery?.substringBefore('%')?.trim()?.toIntOrNull() in 0..100) {
                            Text(battery.orEmpty().substringBefore('%') + "%", color = palette.primary,
                                fontWeight = FontWeight.Bold, modifier = Modifier.padding(end = 12.dp))
                        }
                        FilledTonalIconButton(onClick = { settingsOpen = true }, modifier = Modifier.size(48.dp)) {
                            Icon(painterResource(R.drawable.ic_appearance), contentDescription = "Configurações")
                        }
                    }
                }
                item {
                    val action = if (!hasRing) discover else home?.action ?: PanelAction("Iniciar check-up", false) {}
                    val end = if (palette == RingPalette.MENTA) Color(0xFF88A8F6) else palette.accent.copy(alpha = .85f)
                    CompositionLocalProvider(LocalContentColor provides palette.onAccent) {
                        Column(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(palette.accent, end)),
                            RoundedCornerShape(24.dp)).padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    val mode = when {
                                        home?.stage != null -> "AO VIVO"
                                        home?.pulse != null || home?.oxygen != null -> "ÚLTIMA SESSÃO"
                                        else -> "PULSO E SpO₂"
                                    }
                                    Text("COLMI R12   /   $mode", fontSize = 11.sp, letterSpacing = 1.4.sp)
                                    Text("Check-up", fontSize = 34.sp, fontWeight = FontWeight.Black, letterSpacing = (-1).sp)
                                }
                                RingIllustration(palette, Modifier.size(72.dp, 56.dp))
                            }
                            Row(Modifier.fillMaxWidth()) {
                                CheckValue("Pulso", home?.pulse, "bpm", home?.stage == Reading.HEART)
                                CheckValue("Oxigênio", home?.oxygen, "%", home?.stage == Reading.OXYGEN)
                            }
                            Text(status, style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                            Button(onClick = action.run, enabled = action.enabled, modifier = Modifier.fillMaxWidth(),
                                colors = ButtonDefaults.buttonColors(containerColor = palette.onAccent, contentColor = palette.accent)) {
                                Text(action.title)
                            }
                        }
                    }
                }
                item {
                    Surface(onClick = { ask = true }, shape = RoundedCornerShape(22.dp), color = palette.card) {
                        Row(Modifier.fillMaxWidth().padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("GEMINI", color = palette.primary, fontSize = 11.sp, letterSpacing = 2.sp)
                                Text("Perguntar ao histórico", fontWeight = FontWeight.Bold, fontSize = 19.sp)
                                Text("Escolha o período e revise os dados", color = palette.muted, fontSize = 13.sp)
                            }
                            Text("↗", color = palette.primary, fontSize = 26.sp)
                        }
                    }
                }
                item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (hasRing) ActionButton(sync, Modifier.weight(1f))
                        if (hasRing) ActionButton(discover, Modifier.weight(1f))
                        else Text("Selecione seu R12 para medir pulso e oxigênio.", color = palette.muted)
                    }
                }
                for (device in devices) item { ActionButton(device) }
                if (stop != null) item { ActionButton(stop, primary = true) }
                if (section != null) {
                    item {
                        Column {
                            TabRow(selectedTabIndex = area.ordinal) {
                                for (choice in RingArea.entries) {
                                    Tab(selected = choice == area,
                                        onClick = { if (choice != area) sectionTitle = choice.sections.first() },
                                        text = { Text(choice.label) })
                                }
                            }
                            key(area) {
                                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    for (title in area.sections) {
                                        FilterChip(selected = section.title == title, onClick = { sectionTitle = title },
                                            label = { Text(title) }, shape = CircleShape)
                                    }
                                }
                            }
                        }
                    }
                    if (section.title == "Gestos e toque") item(key = "gesture-lab") {
                        MotionLabPanel(motionLab, gestures = true, startMotion, stop)
                    }
                    for ((index, metric) in section.metrics.withIndex()) item(key = "metric-" + metric.title) {
                        MetricCard(metric, index == 0, palette)
                    }
                    if (section.title == "Dispositivo") item(key = "accelerometer-live") {
                        MotionLabPanel(motionLab, gestures = false, startMotion, stop)
                    }
                }
                item(key = "version") { VersionInfo(updates) }
            }
        }
        if (ask) key(home?.ring) {
            HistoryAssistant(home?.ring) { ask = false }
        }
        if (settingsOpen && dialog == null) {
            SettingsDialog(updates, background, palette, mini, { choice ->
                appearance.palette = choice
                palette = choice
                updateRingWidgets(context)
            }, { choice ->
                appearance.miniMetric = choice
                mini = choice
                updateRingWidgets(context)
            }, { settingsOpen = false })
        }
        when (dialog) {
            null -> Unit
            is PanelDialog.Choice -> AlertDialog(
                onDismissRequest = onDismiss,
                title = { Text(dialog.title) },
                text = {
                    Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                        dialog.options.forEachIndexed { index, option ->
                            TextButton(modifier = Modifier.fillMaxWidth(), onClick = {
                                onDismiss()
                                dialog.choose(index)
                            }) { Text(option) }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
            )
            is PanelDialog.History -> AlertDialog(
                onDismissRequest = onDismiss,
                title = { Text(dialog.title) },
                text = {
                    Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (dialog.chart != null) ReadingChart(dialog.chart)
                        else if (dialog.points.isNotEmpty()) HistoryChart(dialog.points, dialog.lastSlot)
                        dialog.sleep.forEach { SleepStageChart(it) }
                        Text(dialog.body)
                    }
                },
                confirmButton = { TextButton(onClick = onDismiss) { Text("Fechar") } }
            )
        }
    }
}

@Composable
private fun RowScope.CheckValue(label: String, value: Int?, unit: String, active: Boolean) {
    Column(Modifier.weight(1f)) {
        Text(if (active) "Medindo…" else label, fontSize = 13.sp)
        Text("${value ?: "—"} $unit", fontSize = 22.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun RingIllustration(palette: RingPalette, modifier: Modifier) {
    Canvas(modifier) {
        rotate(-30f) {
            val left = size.width * .15f
            val top = size.height * .23f
            val oval = Size(size.width * .7f, size.height * .42f)
            val stroke = Stroke(width = size.minDimension * .14f)
            drawOval(palette.onAccent, Offset(left, top + size.height * .12f), oval, style = stroke)
            drawOval(palette.onAccent.copy(alpha = .55f), Offset(left, top), oval, style = stroke)
            drawArc(palette.onPrimary, 199f, 64f, false, Offset(left, top), oval,
                style = Stroke(width = size.minDimension * .035f))
        }
    }
}

@Composable
private fun MetricCard(metric: PanelMetric, featured: Boolean, palette: RingPalette) {
    Surface(color = if (featured) palette.tint else palette.card, contentColor = palette.ink,
        shape = RoundedCornerShape(22.dp)) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(metric.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            val isSleep = metric.title == "Sono"
            if (isSleep) {
                ActionButton(metric.action, Modifier.wrapContentWidth())
                metric.secondary?.let { ActionButton(it, Modifier.wrapContentWidth(), primary = true) }
                if (metric.sleep != null && metric.sleep.segments.any { it.second > 0 && it.first in 2..5 }) {
                    SleepStageChart(metric.sleep)
                } else {
                    Text("Sincronize com o anel para carregar o gráfico de sono.",
                        style = MaterialTheme.typography.bodyMedium, color = palette.muted)
                }
            }
            val summary = if (isSleep) metric.value.substringBefore("\n\n") else metric.value
            val headline = summary.substringBefore('\n')
            Text(headline, style = if (headline.length <= 20 && headline != "Sem leitura") MaterialTheme.typography.headlineMedium
                else MaterialTheme.typography.bodyLarge)
            summary.substringAfter('\n', "").takeIf { it.isNotEmpty() }?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = palette.muted)
            }
            metric.chart?.let { ReadingChart(it) }
            if (!isSleep) {
                ActionButton(metric.action, Modifier.wrapContentWidth(), primary = featured)
                metric.secondary?.let { ActionButton(it, Modifier.wrapContentWidth()) }
            }
        }
    }
}

@Composable
private fun ActionButton(action: PanelAction, modifier: Modifier = Modifier.fillMaxWidth(), primary: Boolean = false) {
    if (primary) {
        Button(onClick = action.run, enabled = action.enabled, modifier = modifier) { Text(action.title) }
    } else {
        FilledTonalButton(onClick = action.run, enabled = action.enabled, modifier = modifier) { Text(action.title) }
    }
}

@Composable
private fun VersionInfo(updates: UpdateControls) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("COLMI R12 · v${updates.version}", style = MaterialTheme.typography.bodySmall)
        updates.available?.let { tag ->
            ActionButton(PanelAction("Atualizar para $tag", !updates.checking, updates.install), primary = true)
        }
    }
}

@Composable
private fun SettingsDialog(
    updates: UpdateControls, background: PanelAction,
    palette: RingPalette, mini: MiniMetric, selectPalette: (RingPalette) -> Unit,
    selectMetric: (MiniMetric) -> Unit, close: () -> Unit
) {
    AlertDialog(onDismissRequest = close, title = { Text("Configurações") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Atualizações", style = MaterialTheme.typography.titleSmall)
            VersionInfo(updates)
            ActionButton(PanelAction(if (updates.checking) "Verificando…" else "Verificar atualizações",
                !updates.checking, updates.checkNow))
            HorizontalDivider()
            ActionButton(background)
            HorizontalDivider()
            Text("Paleta do app e dos widgets", style = MaterialTheme.typography.titleSmall)
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for (option in RingPalette.entries) {
                    val selected = option == palette
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                        .background(if (selected) palette.tint else palette.card)
                        .selectable(selected, role = Role.RadioButton, onClick = { selectPalette(option) })
                        .heightIn(min = 48.dp).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Row(Modifier.clip(CircleShape)) {
                            for (color in listOf(option.primary, option.accent, option.tint)) {
                                Spacer(Modifier.size(width = 12.dp, height = 24.dp).background(color))
                            }
                        }
                        Text(option.label, Modifier.weight(1f).padding(horizontal = 10.dp))
                        RadioButton(selected, onClick = null)
                    }
                }
            }
            Text("Leitura do widget 1 × 1", style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(top = 6.dp))
            Column(Modifier.selectableGroup()) {
                for (option in MiniMetric.entries) {
                    Row(Modifier.fillMaxWidth().selectable(mini == option, role = Role.RadioButton,
                        onClick = { selectMetric(option) }).heightIn(min = 48.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(mini == option, onClick = null)
                        Text(option.label, Modifier.padding(start = 10.dp))
                    }
                }
            }
        }
    }, confirmButton = { TextButton(onClick = close) { Text("Concluir") } })
}

@Composable
private fun HistoryChart(points: Map<Int, Int>, lastSlot: Int) {
    val color = MaterialTheme.colorScheme.primary
    val axis = MaterialTheme.colorScheme.onSurfaceVariant
    val minimum = minOf(0, points.values.min())
    val range = (points.values.max() - minimum).coerceAtLeast(1)
    Canvas(Modifier.fillMaxWidth().height(104.dp).padding(horizontal = 4.dp)) {
        val bottom = size.height - 4.dp.toPx()
        drawLine(axis, Offset(0f, bottom), Offset(size.width, bottom), 1.dp.toPx())
        var previous: Pair<Int, Offset>? = null
        for ((index, value) in points.toSortedMap()) {
            val point = Offset(index.toFloat() / lastSlot.coerceAtLeast(1) * size.width,
                bottom - (value - minimum).toFloat() / range * (bottom - 4.dp.toPx()))
            previous?.let { (slot, offset) ->
                if (slot + 1 == index) drawLine(color, offset, point, 2.dp.toPx())
            }
            drawCircle(color, 2.dp.toPx(), point)
            previous = index to point
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text("00:00", style = MaterialTheme.typography.labelSmall)
        Text("23:59", style = MaterialTheme.typography.labelSmall)
    }
}
