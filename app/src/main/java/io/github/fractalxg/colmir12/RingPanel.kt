package io.github.fractalxg.colmir12

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

internal data class PanelAction(val title: String, val enabled: Boolean, val run: () -> Unit)
internal data class PanelMetric(val title: String, val value: String, val action: PanelAction, val secondary: PanelAction?)
internal data class PanelSection(val title: String, val metrics: List<PanelMetric>)

internal sealed interface PanelDialog {
    data class Choice(val title: String, val options: List<String>, val choose: (Int) -> Unit) : PanelDialog
    data class History(val title: String, val body: String, val points: Map<Int, Int>, val lastSlot: Int) : PanelDialog
}

private val ringColors = darkColorScheme(
    primary = Color(0xFF91F1CE), onPrimary = Color(0xFF0D211C),
    background = Color(0xFF0D1719), onBackground = Color(0xFFF0FAF7),
    surface = Color(0xFF172628), onSurface = Color(0xFFF0FAF7),
    surfaceVariant = Color(0xFF243937), onSurfaceVariant = Color(0xFFA6BFBB)
)

@Composable
internal fun RingPanel(
    status: String,
    sections: List<PanelSection>,
    devices: List<PanelAction>,
    discover: PanelAction,
    sync: PanelAction,
    background: PanelAction,
    stop: PanelAction?,
    update: PanelAction?,
    dialog: PanelDialog?,
    onDismiss: () -> Unit
) {
    MaterialTheme(colorScheme = ringColors) {
        Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("COLMI R12", style = MaterialTheme.typography.headlineLarge)
                        Text(status, style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                    }
                }
                if (update != null) item { ActionButton(update) }
                item { ActionButton(discover, primary = true) }
                for (device in devices) item { ActionButton(device) }
                item { ActionButton(sync) }
                item { ActionButton(background) }
                if (stop != null) item { ActionButton(stop, primary = true) }
                for (section in sections) {
                    item(key = "section-${section.title}") {
                        Text(section.title, style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 12.dp))
                    }
                    for (metric in section.metrics) item(key = "metric-${metric.title}") {
                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(metric.title, style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(metric.value, style = MaterialTheme.typography.titleMedium)
                                ActionButton(metric.action)
                                metric.secondary?.let { ActionButton(it) }
                            }
                        }
                    }
                }
            }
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
                        if (dialog.points.isNotEmpty()) HistoryChart(dialog.points, dialog.lastSlot)
                        Text(dialog.body)
                    }
                },
                confirmButton = { TextButton(onClick = onDismiss) { Text("Fechar") } }
            )
        }
    }
}

@Composable
private fun ActionButton(action: PanelAction, primary: Boolean = false) {
    if (primary) {
        Button(onClick = action.run, enabled = action.enabled, modifier = Modifier.fillMaxWidth()) {
            Text(action.title)
        }
    } else {
        FilledTonalButton(onClick = action.run, enabled = action.enabled, modifier = Modifier.fillMaxWidth()) {
            Text(action.title)
        }
    }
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
