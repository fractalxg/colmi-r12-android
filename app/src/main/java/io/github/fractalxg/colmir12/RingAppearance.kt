package io.github.fractalxg.colmir12

import android.content.Context
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

internal enum class RingPalette(
    val label: String, val page: Color, val card: Color, val ink: Color, val muted: Color,
    val primary: Color, val onPrimary: Color, val tint: Color, val accent: Color, val onAccent: Color
) {
    MENTA("Menta noturna", Color(0xFF101419), Color(0xFF1B2129), Color(0xFFF3F7FA), Color(0xFFB2BDC9),
        Color(0xFF8DF2CE), Color(0xFF10231E), Color(0xFF24343A), Color(0xFF8DF2CE), Color(0xFF101419)),
    LAVANDA("Lavanda", Color(0xFFF9F2FB), Color(0xFFFFFBFF), Color(0xFF2C1835), Color(0xFF67556F),
        Color(0xFF62338B), Color.White, Color(0xFFEDDAFA), Color(0xFFC79AFF), Color(0xFF30114F)),
    CORAL("Coral", Color(0xFFFFF3ED), Color(0xFFFFFBF8), Color(0xFF341D24), Color(0xFF71585D),
        Color(0xFF8E3646), Color.White, Color(0xFFFFDBD4), Color(0xFFFFAB9E), Color(0xFF501B2A)),
    OCEANO("Oceano", Color(0xFFF0F6FB), Color(0xFFFAFCFF), Color(0xFF152C3C), Color(0xFF4A6170),
        Color(0xFF205A80), Color.White, Color(0xFFD5EAF9), Color(0xFF92CAEE), Color(0xFF102F48)),
    PISTACHE("Pistache", Color(0xFFF3F7EB), Color(0xFFFCFDF6), Color(0xFF233019), Color(0xFF56634B),
        Color(0xFF3B6132), Color.White, Color(0xFFE1EACF), Color(0xFFB3DA86), Color(0xFF243B10)),
    AMEIXA("Ameixa escura", Color(0xFF19141F), Color(0xFF251D2E), Color(0xFFF6EBFC), Color(0xFFCAB7D4),
        Color(0xFFD6B1FF), Color(0xFF352044), Color(0xFF3F314B), Color(0xFF55356B), Color(0xFFF5E7FF));

    val dark get() = this == AMEIXA || this == MENTA

    fun scheme() = (if (dark) darkColorScheme() else lightColorScheme()).copy(
        background = page, onBackground = ink, surface = card, onSurface = ink,
        primary = primary, onPrimary = onPrimary, primaryContainer = accent, onPrimaryContainer = onAccent,
        secondary = primary, onSecondary = onPrimary, secondaryContainer = tint, onSecondaryContainer = ink,
        surfaceVariant = tint, onSurfaceVariant = muted, outline = muted,
        outlineVariant = muted.copy(alpha = 0.42f), surfaceContainer = card,
        surfaceContainerHigh = card, surfaceContainerHighest = tint, surfaceTint = primary
    )
}

internal enum class MiniMetric(val label: String) {
    BATTERY("Bateria"), HEART("Pulso"), STEPS("Passos")
}

internal class RingAppearance(context: Context) {
    val storage = context.getSharedPreferences("ring_appearance", Context.MODE_PRIVATE)
    var palette: RingPalette
        get() = RingPalette.entries.find { it.name == storage.getString("palette", null) } ?: RingPalette.MENTA
        set(value) { storage.edit().putString("palette", value.name).apply() }
    var miniMetric: MiniMetric
        get() = MiniMetric.entries.find { it.name == storage.getString("mini_metric", null) } ?: MiniMetric.BATTERY
        set(value) { storage.edit().putString("mini_metric", value.name).apply() }
}
