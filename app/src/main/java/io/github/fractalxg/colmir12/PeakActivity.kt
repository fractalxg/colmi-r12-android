package io.github.fractalxg.colmir12

import java.util.Locale
import kotlin.math.roundToInt

internal fun peakActivity(steps: ReadingChartData?, heart: ReadingChartData?): String? {
    val date = steps?.caption ?: return null
    if (steps.interval != 15 || heart == null || heart.caption != date || heart.interval == null) return null
    val peak = steps.samples.filter { it.position in 0..1425 && it.low > 0 }
        .maxByOrNull { it.low } ?: return null
    val pulse = heart.samples.filter { it.position in peak.position until peak.position + 15 && it.low in 25..240 }
    if (pulse.isEmpty()) return null

    fun time(minute: Int) = String.format(Locale.ROOT, "%02d:%02d", minute / 60, minute % 60)
    val average = pulse.map { it.low }.average().roundToInt()
    val count = if (pulse.size == 1) "1 medição" else "${pulse.size} medições"
    return "Pico de passos registrado · $date\n${time(peak.position)}–${time(peak.position + 15)}" +
        " · ${peak.low} passos\nMédia de $average bpm ($count)"
}
