package io.github.fractalxg.colmir12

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

internal fun dailyReading(metric: String, record: PanelDialog.History): DailyReading? {
    if (metric == "CHECKUP") {
        val pulse = Regex("""pulso (\d+) bpm""").find(record.body)?.groupValues?.get(1)?.toIntOrNull()
        val oxygen = Regex("""SpO₂ (\d+)%""").find(record.body)?.groupValues?.get(1)?.toIntOrNull()
        if (pulse == null && oxygen == null) return null
        return DailyReading("último check-up: ${checkupSummary(pulse, oxygen)}", buildMap {
            pulse?.let { put(Measure.LIVE_HEART, it.toDouble()) }
            oxygen?.let { put(Measure.LIVE_OXYGEN, it.toDouble()) }
        })
    }
    if (metric == "SLEEP") {
        val minutes = record.sleep.flatMap { it.segments }.filter { it.first in 2..4 }.sumOf { it.second }
        if (minutes <= 0) return null
        return DailyReading("sono $minutes min", mapOf(Measure.SLEEP to minutes.toDouble()))
    }
    if (metric == "STEPS") {
        val text = Regex("""[\d., ]+ passos""").find(record.body.substringBefore('\n'))?.value?.trim() ?: return null
        val total = text.filter { it.isDigit() }.toDoubleOrNull() ?: return null
        return DailyReading(text, mapOf(Measure.STEPS to total))
    }
    val points = record.chart?.takeIf { it.interval != null }?.samples?.takeIf { it.isNotEmpty() } ?: return null
    val count = "(n=${points.size})"
    if (metric == "OXYGEN_HISTORY") {
        val low = points.minOf { it.low }
        val high = points.maxOf { it.high }
        return DailyReading("SpO₂ $low–$high% $count", mapOf(
            Measure.MIN_OXYGEN to low.toDouble(), Measure.MAX_OXYGEN to high.toDouble()))
    }
    val (measure, label) = when (metric) {
        "HEART_HISTORY" -> Measure.HEART to "pulso médio"
        "HRV" -> Measure.HRV to "HRV média"
        "STRESS" -> Measure.STRESS to "estresse médio"
        else -> return null
    }
    val average = points.map { it.low }.average()
    return DailyReading("$label ${average.roundToInt()} ${measure.unit} $count", mapOf(measure to average))
}
