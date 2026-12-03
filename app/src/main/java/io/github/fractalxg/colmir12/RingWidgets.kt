package io.github.fractalxg.colmir12

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.LocalSize
import androidx.glance.GlanceModifier
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.*
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal data class SavedReading(val text: String, val time: Long) {
    private fun localTime() = Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault())
    fun isToday() = localTime().toLocalDate() == LocalDate.now()
    fun dateLabel(): String = localTime().format(DateTimeFormatter.ofPattern("dd/MM"))
    fun timeLabel(): String = localTime().format(DateTimeFormatter.ofPattern("HH:mm"))
}

internal class RingSnapshots(private val context: Context) {
    internal val storage = context.getSharedPreferences("ring_snapshots", Context.MODE_PRIVATE)
    var backgroundEnabled: Boolean
        get() = storage.getBoolean("background_enabled", false)
        set(value) { storage.edit().putBoolean("background_enabled", value).apply() }

    val address: String? get() = storage.getString("address", null)
    val ringName: String get() = storage.getString("ring_name", "COLMI R12") ?: "COLMI R12"
    val lastReading: SavedReading?
        get() = storage.getLong("last_reading", 0).takeIf { it > 0 }?.let { SavedReading("", it) }

    fun select(address: String, name: String) {
        val edit = storage.edit()
        if (this.address != address) edit.clear().putBoolean("background_enabled", backgroundEnabled)
        edit.putString("address", address).putString("ring_name", name).apply()
        updateRingWidgets(context)
    }

    private val archive by lazy { RingArchive(context) }

    fun save(metric: String, text: String) {
        val now = System.currentTimeMillis()
        if (metric == "BATTERY") address?.let { archive.saveBattery(it, now, text) }
        storage.edit().putString(metric, text).putLong("${metric}_time", now)
            .putLong("last_reading", now).apply()
        updateRingWidgets(context)
    }

    fun workouts(): JSONArray = JSONArray(storage.getString("workouts", "[]") ?: "[]")

    fun saveWorkouts(history: JSONArray) {
        storage.edit().putString("workouts", history.toString()).apply()
    }

    fun read(metric: String): SavedReading? {
        val text = storage.getString(metric, null) ?: return null
        return SavedReading(text, storage.getLong("${metric}_time", 0))
    }
}

private val widgetScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
private val summaryWidget = SummaryRingWidget()
private val batteryWidget = BatteryRingWidget()
private val miniWidget = MiniRingWidget()

internal fun updateRingWidgets(context: Context) {
    val app = context.applicationContext
    for (widget in listOf(summaryWidget, batteryWidget, miniWidget)) {
        widgetScope.launch { widget.updateAll(app) }
    }
}

private enum class WidgetLayout { SUMMARY, BATTERY, MINI }

private data class WidgetSnapshot(
    val palette: RingPalette, val miniMetric: MiniMetric, val miniValue: String,
    val battery: String, val updated: String, val steps: String,
    val heart: String, val oxygen: String, val sleep: String
)

private fun widgetData(snapshots: RingSnapshots, appearance: RingAppearance, layout: WidgetLayout): WidgetSnapshot {
    val battery = snapshots.read("BATTERY")
    val batteryValue = battery?.text?.substringBefore(" · ") ?: "—"
    val updated = if (layout == WidgetLayout.BATTERY) battery else snapshots.lastReading
    val timestamp = updated?.let {
        val at = if (it.isToday()) it.timeLabel() else it.dateLabel()
        if (layout == WidgetLayout.BATTERY && it.text.endsWith("Carregando")) "Carregando · " + at
        else "Atualizado · " + at
    } ?: "Abra o app para sincronizar"

    val steps = snapshots.read("STEPS")?.takeUnless { it.text.startsWith("Sem registros") }
    val stepLabel = steps?.let {
        val count = it.text.lineSequence().first()
        if (it.isToday()) count else count + " · " + it.dateLabel()
    }
    val heart = listOfNotNull(
        snapshots.read("HEART")?.takeIf { it.text.endsWith("bpm (última leitura)") },
        snapshots.read("SYNC_HEART")
    ).maxByOrNull { it.time }
    val oxygen = snapshots.read("OXYGEN")?.takeIf { it.isToday() && it.text.endsWith("%") }
        ?: snapshots.read("SYNC_OXYGEN")
    val metric = appearance.miniMetric
    val miniValue = when (metric) {
        MiniMetric.BATTERY -> batteryValue
        MiniMetric.HEART -> heart?.takeIf { it.isToday() }?.text?.substringBefore(" bpm") ?: "—"
        MiniMetric.STEPS -> steps?.takeIf { it.isToday() }?.text?.substringBefore(" passos") ?: "—"
    }
    return WidgetSnapshot(appearance.palette, metric, miniValue, batteryValue, timestamp, stepLabel ?: "—",
        heart?.text?.substringBefore(" (") ?: "—", oxygen?.text ?: "—", snapshots.read("SYNC_SLEEP")?.text ?: "—")
}

private class SummaryRingWidget : RingWidget(WidgetLayout.SUMMARY)
private class BatteryRingWidget : RingWidget(WidgetLayout.BATTERY)
private class MiniRingWidget : RingWidget(WidgetLayout.MINI)

private open class RingWidget(private val layout: WidgetLayout) : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snapshots = RingSnapshots(context)
        val appearance = RingAppearance(context)
        provideContent {
            val changes = remember {
                callbackFlow {
                    val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
                        trySend(widgetData(snapshots, appearance, layout))
                    }
                    snapshots.storage.registerOnSharedPreferenceChangeListener(listener)
                    appearance.storage.registerOnSharedPreferenceChangeListener(listener)
                    trySend(widgetData(snapshots, appearance, layout))
                    awaitClose {
                        snapshots.storage.unregisterOnSharedPreferenceChangeListener(listener)
                        appearance.storage.unregisterOnSharedPreferenceChangeListener(listener)
                    }
                }
            }
            val snapshot by changes.collectAsState(widgetData(snapshots, appearance, layout))
            WidgetContent(snapshot, layout)
        }
    }
}

@Composable
private fun WidgetContent(data: WidgetSnapshot, layout: WidgetLayout) {
    val palette = data.palette
    val size = LocalSize.current
    val root = GlanceModifier.fillMaxSize().appWidgetBackground().cornerRadius(if (layout == WidgetLayout.MINI) 22.dp else 24.dp)
        .background(if (layout == WidgetLayout.SUMMARY) palette.tint else palette.accent)
        .clickable(actionStartActivity<MainActivity>())
    val ink = ColorProvider(palette.ink)
    val accentInk = ColorProvider(palette.onAccent)
    when (layout) {
        WidgetLayout.MINI -> {
            val label = if (data.miniMetric == MiniMetric.HEART) "bpm" else data.miniMetric.label
            val font = ((size.width.value - 4f) / (data.miniValue.length.coerceAtLeast(2) * 0.7f))
                .coerceIn(10f, if (size.height < 52.dp) 18f else 24f)
            Column(root.padding(2.dp), verticalAlignment = Alignment.CenterVertically, horizontalAlignment = Alignment.CenterHorizontally) {
                Text(data.miniValue, style = TextStyle(color = accentInk, fontSize = font.sp, fontWeight = FontWeight.Bold), maxLines = 1)
                Text(label, style = TextStyle(color = accentInk, fontSize = 10.sp), maxLines = 1)
            }
        }
        WidgetLayout.BATTERY -> {
            Column(root.padding(horizontal = 8.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Bateria", GlanceModifier.defaultWeight(), style = TextStyle(color = accentInk, fontSize = 12.sp), maxLines = 1)
                    Text(data.battery, style = TextStyle(color = accentInk, fontSize = 18.sp, fontWeight = FontWeight.Bold), maxLines = 1)
                }
                val level = data.battery.removeSuffix("%").trim().toIntOrNull()
                if (level != null && level in 0..100 && size.height >= 45.dp) {
                    LinearProgressIndicator(level / 100f, GlanceModifier.fillMaxWidth().height(4.dp),
                        color = accentInk, backgroundColor = ColorProvider(palette.tint))
                }
                Text(data.updated, style = TextStyle(color = accentInk, fontSize = 10.sp), maxLines = 1)
            }
        }
        WidgetLayout.SUMMARY -> {
            Column(root.padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("COLMI R12", GlanceModifier.defaultWeight(),
                        style = TextStyle(color = ink, fontSize = 15.sp, fontWeight = FontWeight.Bold), maxLines = 1)
                    Text("Bat. " + data.battery, GlanceModifier.cornerRadius(12.dp).background(palette.accent)
                        .padding(horizontal = 6.dp), style = TextStyle(color = accentInk, fontSize = 11.sp), maxLines = 1)
                }
                Row(GlanceModifier.fillMaxWidth().padding(top = 2.dp)) {
                    WidgetMetric("Passos", data.steps, GlanceModifier.defaultWeight(), palette)
                    WidgetMetric("Pulso", data.heart, GlanceModifier.defaultWeight(), palette)
                }
                Row(GlanceModifier.fillMaxWidth().padding(top = 2.dp)) {
                    WidgetMetric("Oxigênio", data.oxygen, GlanceModifier.defaultWeight(), palette)
                    WidgetMetric("Sono", data.sleep, GlanceModifier.defaultWeight(), palette)
                }
                Text(data.updated, style = TextStyle(color = ColorProvider(palette.muted), fontSize = 10.sp), maxLines = 1)
            }
        }
    }
}

@Composable
private fun WidgetMetric(title: String, value: String, modifier: GlanceModifier, palette: RingPalette) {
    val tile = if (LocalSize.current.height >= 140.dp) modifier.padding(end = 3.dp)
        .cornerRadius(12.dp).background(palette.card).padding(horizontal = 7.dp, vertical = 3.dp)
    else modifier
    Column(tile) {
        Text(title, style = TextStyle(color = ColorProvider(palette.muted), fontSize = 10.sp), maxLines = 1)
        Text(value, style = TextStyle(color = ColorProvider(palette.ink), fontSize = 13.sp, fontWeight = FontWeight.Bold), maxLines = 1)
    }
}

class RingSummaryWidget : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget get() = summaryWidget
}

class RingBatteryWidget : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget get() = batteryWidget
}

class RingMiniWidget : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget get() = miniWidget
}
