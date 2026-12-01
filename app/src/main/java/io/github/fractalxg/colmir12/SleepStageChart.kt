package io.github.fractalxg.colmir12

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

internal data class SleepChartData(val interval: String, val segments: List<Pair<Int, Int>>)

private enum class SleepStage(val code: Int, val label: String, val color: Color) {
    AWAKE(5, "Acordado", Color(0xFFE98C4C)),
    REM(4, "REM", Color(0xFFBC65BD)),
    LIGHT(2, "Leve", Color(0xFF4697D5)),
    DEEP(3, "Profundo", Color(0xFF7166D8))
}

@Composable
internal fun SleepStageChart(night: SleepChartData) {
    val total = night.segments.sumOf { (_, minutes) -> minutes.coerceAtLeast(0) }
    if (total == 0) return
    val grid = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f)
    Text(night.interval, style = MaterialTheme.typography.titleSmall)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column {
            for (stage in SleepStage.entries) {
                Box(Modifier.height(28.dp), contentAlignment = Alignment.CenterStart) {
                    Text(stage.label, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        Canvas(Modifier.weight(1f).height(112.dp)) {
            val lane = size.height / SleepStage.entries.size
            for (index in SleepStage.entries.indices) {
                val y = (index + .5f) * lane
                drawLine(grid, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
            }
            var elapsed = 0
            for ((code, duration) in night.segments) {
                val minutes = duration.coerceAtLeast(0)
                val x = size.width * elapsed / total
                val width = size.width * minutes / total
                val row = SleepStage.entries.indexOfFirst { it.code == code }
                if (row >= 0 && minutes > 0) {
                    drawRect(SleepStage.entries[row].color, Offset(x, lane * (row + .2f)), Size(width, lane * .6f))
                }
                elapsed += minutes
            }
        }
    }
}
