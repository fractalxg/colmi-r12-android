package io.github.fractalxg.colmir12

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.PathEffect
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

internal data class ChartSample(val position: Int, val low: Int, val high: Int = low, val note: String? = null)
internal data class ReadingChartData(
    val samples: List<ChartSample>, val unit: String, val labels: List<String>,
    val lastPosition: Int, val bars: Boolean = false, val caption: String? = null, val interval: Int? = null
)

private val timedRow = Regex("""^(\d{2}):(\d{2}) · (-?\d+)(?:[–-](\d+))?""")
private val motionRow = Regex("""X (-?\d+)\s+Y (-?\d+)\s+Z (-?\d+)""")
private val workoutRow = Regex("""BPM médio (\d+) · Pico (\d+)""")

internal fun readingChart(metric: String, body: String, caption: String? = null): ReadingChartData? {
    val unit = when (metric) {
        "STEPS" -> "passos"
        "HEART", "HEART_HISTORY", "WORKOUT" -> "bpm"
        "OXYGEN", "OXYGEN_HISTORY", "BATTERY" -> "%"
        "STRESS" -> "/100"
        "HRV" -> "ms"
        "MOTION" -> "valor bruto"
        else -> return null
    }
    if (metric == "MOTION") {
        val match = motionRow.find(body) ?: return null
        val samples = match.groupValues.drop(1).mapIndexed { index, value -> ChartSample(index, value.toInt()) }
        return ReadingChartData(samples, unit, listOf("X", "Y", "Z"), 2, bars = true)
    }
    if (metric == "WORKOUT") {
        val match = workoutRow.find(body)
        if (match != null) {
            val samples = match.groupValues.drop(1).mapIndexed { index, value -> ChartSample(index, value.toInt()) }
            return ReadingChartData(samples, unit, listOf("Média", "Pico"), 1, bars = true)
        }
    }
    val timed = body.lineSequence().mapNotNull { row ->
        val match = timedRow.find(row) ?: return@mapNotNull null
        val (_, hour, minute, minimum, maximum) = match.groupValues
        val low = minimum.toInt()
        ChartSample(hour.toInt() * 60 + minute.toInt(), low, maximum.toIntOrNull() ?: low, row.substringAfter(" · ", "").substringAfter(" · ", "").ifBlank { null })
    }.distinctBy { it.position }.sortedBy { it.position }.toList()
    if (timed.isNotEmpty()) {
        return ReadingChartData(timed, unit, listOf("00:00", "12:00", "23:59"), 1439,
            bars = metric == "STEPS", caption = caption, interval = when (metric) {
                "STEPS" -> 15
                "OXYGEN_HISTORY" -> 60
                "STRESS", "HRV" -> 30
                else -> 5
            })
    }
    val token = when (metric) {
        "STEPS" -> Regex("""([\d.]+) passos""")
        "STRESS" -> Regex("""(\d+)/100""")
        "HEART", "HEART_HISTORY", "WORKOUT" -> Regex("""(\d+) bpm""")
        "HRV" -> Regex("""(\d+) ms""")
        "OXYGEN_HISTORY" -> Regex("""(\d+)–(\d+)%""")
        else -> Regex("""(\d+)%""")
    }
    val match = token.find(body.lineSequence().firstOrNull().orEmpty()) ?: return null
    val number = match.groupValues[1].replace(".", "").toIntOrNull() ?: return null
    val high = match.groupValues.getOrNull(2)?.toIntOrNull() ?: number
    return ReadingChartData(listOf(ChartSample(0, number, high)), unit,
        listOf(if (high == number) "Valor registrado" else "Faixa registrada"), 0, bars = true, caption = caption)
}

internal fun Modifier.inspectChart(insetDp: Int = 0, select: (Float) -> Unit): Modifier =
    pointerInput(select) {
        fun fraction(x: Float): Float {
            val inset = insetDp.dp.toPx()
            return ((x - inset) / (size.width - 2 * inset).coerceAtLeast(1f)).coerceIn(0f, 1f)
        }
        detectTapGestures { select(fraction(it.x)) }
    }.pointerInput(select) {
        val inset = insetDp.dp.toPx()
        detectHorizontalDragGestures(onDragStart = {
            select(((it.x - inset) / (size.width - 2 * inset).coerceAtLeast(1f)).coerceIn(0f, 1f))
        }) { change, _ ->
            select(((change.position.x - inset) / (size.width - 2 * inset).coerceAtLeast(1f)).coerceIn(0f, 1f))
        }
    }

internal fun chartClock(minute: Int): String {
    val time = Math.floorMod(minute, 1440)
    return "%02d:%02d".format(java.util.Locale.ROOT, time / 60, time % 60)
}

@Composable
internal fun ReadingChart(chart: ReadingChartData) {
    var selected by remember(chart) { mutableStateOf<Int?>(null) }
    val select = remember(chart) { { fraction: Float -> selected = (fraction * chart.lastPosition).roundToInt() } }
    val missing = MaterialTheme.colorScheme.error
    val interval = chart.interval
    val cursor = selected
    val sample = cursor?.let { position -> chart.samples.minByOrNull { kotlin.math.abs(it.position - position) } }
        ?.takeIf { interval == null || kotlin.math.abs(it.position - (cursor ?: 0)) <= interval / 2 }
    if (cursor != null) {
        val label = if (interval != null) chartClock(sample?.position ?: cursor)
            else chart.labels.getOrNull(sample?.position ?: 0).orEmpty()
        val value = sample?.let {
            val number = if (it.low == it.high) "${it.high}" else "${it.low}–${it.high}"
            listOfNotNull("$number ${chart.unit}", it.note).joinToString(" · ")
        } ?: "Sem medição"
        Text(listOf(label, value).filter { it.isNotBlank() }.joinToString(" · "),
            style = MaterialTheme.typography.labelLarge)
    }
    val color = MaterialTheme.colorScheme.primary
    val grid = MaterialTheme.colorScheme.outlineVariant
    val low = minOf(if (chart.bars) 0 else Int.MAX_VALUE, chart.samples.minOf { it.low })
    val high = maxOf(if (chart.bars) 0 else Int.MIN_VALUE, chart.samples.maxOf { it.high })
    val range = (high.toFloat() - low).coerceAtLeast(1f)
    val values = if (low == high) "$high" else "$low–$high"
    Text(listOfNotNull(chart.caption, "$values ${chart.unit}").joinToString(" · "),
        style = MaterialTheme.typography.labelMedium)
    Canvas(Modifier.fillMaxWidth().height(92.dp).inspectChart(9, select).semantics {
        contentDescription = "Gráfico em ${chart.unit}, ${chart.samples.size} valores ou intervalos"
    }) {
        val inset = 9.dp.toPx()
        val width = (size.width - 2 * inset).coerceAtLeast(1f)
        val height = (size.height - 2 * inset).coerceAtLeast(1f)
        fun y(value: Int) = if (low == high) size.height / 2 else inset + height * (high - value) / range
        fun x(position: Int) = if (chart.lastPosition == 0) size.width / 2
            else inset + width * position / chart.lastPosition
        for (division in 0..2) {
            val line = inset + height * division / 2
            drawLine(grid, Offset(inset, line), Offset(inset + width, line))
        }
        if (interval != null) {
            val gaps = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))
            var start = 0
            for (entry in chart.samples) {
                val end = (entry.position - interval / 2).coerceAtLeast(0)
                if (end > start) drawLine(missing, Offset(x(start), size.height - 3.dp.toPx()),
                    Offset(x(end), size.height - 3.dp.toPx()), 2.dp.toPx(), pathEffect = gaps)
                start = entry.position + interval / 2
            }
            if (start < chart.lastPosition) drawLine(missing, Offset(x(start), size.height - 3.dp.toPx()),
                Offset(x(chart.lastPosition), size.height - 3.dp.toPx()), 2.dp.toPx(), pathEffect = gaps)
        }
        cursor?.let {
            val marker = x(sample?.position ?: it)
            drawLine(color, Offset(marker, 0f), Offset(marker, size.height), 1.dp.toPx())
        }
        var previous: ChartSample? = null
        for (sample in chart.samples) {
            val horizontal = x(sample.position)
            val top = y(sample.high)
            val bottom = y(sample.low)
            if (chart.bars && sample.low == sample.high) {
                val baseline = y(0)
                val barWidth = if (chart.lastPosition <= 2) 16.dp.toPx() else (width / 96).coerceIn(1f, 8.dp.toPx())
                drawRect(color, Offset(horizontal - barWidth / 2, minOf(top, baseline)),
                    Size(barWidth, kotlin.math.abs(top - baseline).coerceAtLeast(2.dp.toPx())))
            } else if (sample.low != sample.high) {
                drawLine(color, Offset(horizontal, top), Offset(horizontal, bottom), 3.dp.toPx())
            } else {
                previous?.takeIf { sample.position - it.position <= (interval ?: 30) && it.low == it.high }?.let {
                    drawLine(color, Offset(x(it.position), y(it.high)), Offset(horizontal, top), 1.5.dp.toPx())
                }
                drawCircle(color, 2.dp.toPx(), Offset(horizontal, top))
            }
            previous = sample
        }
    }
    if (interval != null) Text("Tracejado · Sem medição", color = missing, style = MaterialTheme.typography.labelSmall)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        chart.labels.forEach { Text(it, style = MaterialTheme.typography.labelSmall) }
    }
}
