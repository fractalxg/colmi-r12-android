package io.github.fractalxg.colmir12

import java.time.LocalDate
import kotlin.math.roundToInt

internal fun checkupSummary(pulse: Int?, oxygen: Int?) = listOfNotNull(
    pulse?.let { "pulso $it bpm" }, oxygen?.let { "SpO₂ $it%" }
).joinToString(", ")

internal enum class Topic(val label: String, vararg val metrics: String) {
    ALL("Tudo", "STEPS", "SLEEP", "HEART_HISTORY", "OXYGEN_HISTORY", "HRV", "STRESS", "CHECKUP"),
    ROUTINE("Sono e passos", "SLEEP", "STEPS"),
    PULSE("Pulso e SpO₂", "HEART_HISTORY", "OXYGEN_HISTORY"),
    STRESS("HRV e estresse", "HRV", "STRESS"),
    LIVE("Check-ups", "CHECKUP")
}

internal fun dailyValue(metric: String, record: PanelDialog.History): String? {
    if (metric == "CHECKUP") return "último check-up: ${record.body}"
    if (metric == "SLEEP") {
        val minutes = record.sleep.flatMap { it.segments }.filter { it.first in 2..4 }.sumOf { it.second }
        return if (minutes > 0) "sono ${minutes} min" else null
    }
    if (metric == "STEPS") {
        return Regex("""[\d., ]+ passos""").find(record.body.substringBefore('\n'))?.value?.trim()
    }
    val points = record.chart?.takeIf { it.interval != null }?.samples?.takeIf { it.isNotEmpty() } ?: return null
    val label = when (metric) {
        "HEART_HISTORY" -> "pulso médio ${points.map { it.low }.average().roundToInt()} bpm"
        "HRV" -> "HRV média ${points.map { it.low }.average().roundToInt()} ms"
        "STRESS" -> "estresse médio ${points.map { it.low }.average().roundToInt()}/100"
        "OXYGEN_HISTORY" -> "SpO₂ ${points.minOf { it.low }}–${points.maxOf { it.high }}%"
        else -> return null
    }
    return "$label (n=${points.size})"
}

internal fun historyDigest(days: Int, topic: Topic, today: LocalDate,
    read: (String, String) -> PanelDialog.History?): String {
    require(days in 1..30)
    return (days - 1 downTo 0).mapNotNull { offset ->
        val date = today.minusDays(offset.toLong()).toString()
        val values = topic.metrics.mapNotNull { key -> read(key, date)?.let { dailyValue(key, it) } }
        if (values.isEmpty()) null else "$date · " + values.joinToString(" · ")
    }.joinToString("\n")
}
