package io.github.fractalxg.colmir12

import java.time.LocalDate
import java.util.Locale
import kotlin.math.sqrt

internal enum class Measure(val label: String, val unit: String) {
    SLEEP("Sono", "min"), STEPS("Passos", "passos"), HEART("Pulso", "bpm"),
    MIN_OXYGEN("SpO₂ mínima", "%"), MAX_OXYGEN("SpO₂ máxima", "%"),
    HRV("HRV", "ms"), STRESS("Estresse", "/100"),
    LIVE_HEART("Pulso do check-up", "bpm"), LIVE_OXYGEN("SpO₂ do check-up", "%")
}

internal data class DailyReading(val text: String, val values: Map<Measure, Double>)
internal data class Analysis(val daily: String, val statistics: String, val count: Int) {
    fun preview(includeStats: Boolean): String = if (includeStats && statistics.isNotBlank())
        "$daily\n\n$statistics" else daily
}

internal fun personalMedian(samples: List<Double>): Double? {
    if (samples.size < 7) return null
    val sorted = samples.sorted()
    return (sorted[(sorted.size - 1) / 2] + sorted[sorted.size / 2]) / 2
}

private fun centeredProduct(x: List<Double>, y: List<Double>): Double {
    val mx = x.average()
    val my = y.average()
    return x.indices.sumOf { (x[it] - mx) * (y[it] - my) }
}

internal fun dailySlope(values: Map<LocalDate, Double>): Double? {
    if (values.size < 3) return null
    val dates = values.keys.map { it.toEpochDay().toDouble() }
    return centeredProduct(dates, values.values.toList()) / centeredProduct(dates, dates)
}

internal fun pearson(a: Map<LocalDate, Double>, b: Map<LocalDate, Double>): Pair<Double, Int>? {
    val dates = a.keys.intersect(b.keys)
    if (dates.size < 5) return null
    val x = dates.map { a.getValue(it) }
    val y = dates.map { b.getValue(it) }
    val scale = sqrt(centeredProduct(x, x) * centeredProduct(y, y))
    if (scale == 0.0) return null
    return (centeredProduct(x, y) / scale).coerceIn(-1.0, 1.0) to dates.size
}

private val pairs = listOf(
    Measure.SLEEP to Measure.STEPS, Measure.SLEEP to Measure.HEART,
    Measure.SLEEP to Measure.HRV, Measure.SLEEP to Measure.STRESS,
    Measure.HRV to Measure.STRESS, Measure.HEART to Measure.MIN_OXYGEN,
    Measure.LIVE_HEART to Measure.LIVE_OXYGEN
)

private fun Double.display() = String.format(Locale.ROOT, "%.2f", this).removeSuffix(".00")

internal fun analyzeHistory(days: Int, topic: Topic, today: LocalDate,
    read: (String, String) -> PanelDialog.History?): Analysis {
    require(days in 1..30)
    val start = today.minusDays(days - 1L)
    val before = start.minusDays(days.toLong())
    val baseline = start.minusDays(30)
    val series = mutableMapOf<Measure, MutableMap<LocalDate, Double>>()
    val lines = mutableListOf<String>()
    for (offset in 0 until days + 30) {
        val date = baseline.plusDays(offset.toLong())
        val parts = topic.metrics.mapNotNull { key ->
            val record = read(key, date.toString()) ?: return@mapNotNull null
            val reading = dailyReading(key, record) ?: return@mapNotNull null
            for ((measure, value) in reading.values) series.getOrPut(measure) { mutableMapOf() }[date] = value
            reading.text
        }
        if (date >= start && parts.isNotEmpty()) lines.add("$date · ${date.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, Locale("pt", "BR"))} · " + parts.joinToString(" · "))
    }
    if (lines.isEmpty()) return Analysis("", "", 0)
    val current = series.mapValues { (_, data) -> data.filterKeys { it >= start } }
    val report = buildString {
        appendLine("Período atual · $start a $today (hoje pode estar incompleto)")
        appendLine("Anterior · $before a ${start.minusDays(1)}")
        appendLine("Referência pessoal · mediana de $baseline a ${start.minusDays(1)}")
        for ((measure, data) in current) {
            if (data.isEmpty()) continue
            val history = series.getValue(measure).filterKeys { it < start }
            val previous = history.filterKeys { it >= before }
            val mean = data.values.average()
            appendLine()
            appendLine("${measure.label} (${measure.unit})")
            val (week, weekend) = data.entries.filter { it.key < today }.partition { it.key.dayOfWeek.value <= 5 }
            if (week.size >= 2 && weekend.size >= 2) {
                appendLine("Seg–sex ${week.map { it.value }.average().display()} (${week.size} dias) · " +
                    "sáb–dom ${weekend.map { it.value }.average().display()} (${weekend.size} dias)")
            }
            appendLine("Média atual ${mean.display()} · ${data.size}/$days dias")
            if (previous.isNotEmpty()) {
                val prior = previous.values.average()
                appendLine("Anterior ${prior.display()} · ${previous.size}/$days dias · diferença ${(mean - prior).display()}")
            } else appendLine("Sem dados no período anterior")
            val median = personalMedian(history.values.toList())
            if (median == null) appendLine("Referência insuficiente · ${history.size} de 7 dias necessários")
            else appendLine("Referência ${median.display()} · ${history.size}/30 dias · diferença ${(mean - median).display()}")
            if (days >= 3) {
                val slope = dailySlope(data)
                appendLine(if (slope == null) "Tendência exige 3 dias com dados" else "Tendência linear por dia: ${slope.display()}")
            }
        }
        if (days >= 5) {
            appendLine()
            appendLine("Correlações de Pearson · associação não indica causa")
            val correlations = pairs.mapNotNull { (a, b) ->
                val (r, n) = pearson(current[a].orEmpty(), current[b].orEmpty()) ?: return@mapNotNull null
                "${a.label} × ${b.label} · r = ${r.display()} · $n dias em comum"
            }
            val nextSleep = current[Measure.SLEEP].orEmpty().mapKeys { it.key.minusDays(1) }
            val delayed = listOf(Measure.STEPS, Measure.STRESS).mapNotNull { measure ->
                val (r, n) = pearson(current[measure].orEmpty(), nextSleep) ?: return@mapNotNull null
                "${measure.label} × sono registrado no dia seguinte · r = ${r.display()} · $n pares"
            }
            append((correlations + delayed).joinToString("\n").ifEmpty { "São necessários 5 dias em comum e variação nas duas medidas." })
        }
    }
    return Analysis(lines.joinToString("\n"), report.trim(), lines.size)
}
