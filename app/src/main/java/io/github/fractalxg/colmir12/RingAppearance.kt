package io.github.fractalxg.colmir12

import android.content.Context
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color

internal object RingPalette {
    val page = Color(0xFF101419)
    val card = Color(0xFF1B2129)
    val ink = Color(0xFFF3F7FA)
    val muted = Color(0xFFB2BDC9)
    val primary = Color(0xFF8DF2CE)
    val onPrimary = Color(0xFF10231E)
    val tint = Color(0xFF24343A)
    val accent = primary
    val onAccent = page
    val blue = Color(0xFF88A8F6)

    fun scheme() = darkColorScheme().copy(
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

    fun migrateTheme(context: Context) {
        if (storage.contains("palette")) {
            storage.edit().remove("palette").apply()
            updateRingWidgets(context)
        }
    }

    var miniMetric: MiniMetric
        get() = MiniMetric.entries.find { it.name == storage.getString("mini_metric", null) } ?: MiniMetric.BATTERY
        set(value) { storage.edit().putString("mini_metric", value.name).apply() }
}
