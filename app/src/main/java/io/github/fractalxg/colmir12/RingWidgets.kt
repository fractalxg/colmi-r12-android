package io.github.fractalxg.colmir12

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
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

    fun save(metric: String, text: String) {
        val now = System.currentTimeMillis()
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

private fun updateRingWidgets(context: Context) {
    val app = context.applicationContext
    widgetScope.launch {
        summaryWidget.updateAll(app)
        batteryWidget.updateAll(app)
    }
}

private data class WidgetSnapshot(
    val battery: String, val updated: String, val steps: String,
    val heart: String, val oxygen: String, val sleep: String
)

private fun widgetData(snapshots: RingSnapshots, compact: Boolean): WidgetSnapshot {
    val battery = snapshots.read("BATTERY")
    val updated = if (compact) battery else snapshots.lastReading
    val timestamp = updated?.let {
        if (compact && it.text.endsWith("Carregando")) "Carregando · ${it.timeLabel()}"
        else if (it.isToday()) "Atualizado às ${it.timeLabel()}" else "Atualizado em ${it.dateLabel()}"
    } ?: "Abra o app para sincronizar"

    val steps = snapshots.read("STEPS")
    val stepLabel = steps?.takeUnless { it.text.startsWith("Sem registros") }?.let {
        val count = it.text.lineSequence().first()
        if (it.isToday()) count else "$count · ${it.dateLabel()}"
    }
    val heart = snapshots.read("HEART")?.takeIf { it.isToday() && it.text.endsWith("bpm (última leitura)") }
        ?: snapshots.read("SYNC_HEART")
    val oxygen = snapshots.read("OXYGEN")?.takeIf { it.isToday() && it.text.endsWith("%") }
        ?: snapshots.read("SYNC_OXYGEN")
    return WidgetSnapshot(
        battery?.text?.substringBefore(" · ") ?: "—", timestamp, stepLabel ?: "—",
        heart?.text?.substringBefore(" (") ?: "—", oxygen?.text ?: "—",
        snapshots.read("SYNC_SLEEP")?.text ?: "—"
    )
}

private class SummaryRingWidget : RingWidget(false)
private class BatteryRingWidget : RingWidget(true)

private open class RingWidget(private val compact: Boolean) : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snapshots = RingSnapshots(context)
        provideContent {
            val changes = remember {
                callbackFlow {
                    val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
                        trySend(widgetData(snapshots, compact))
                    }
                    snapshots.storage.registerOnSharedPreferenceChangeListener(listener)
                    trySend(widgetData(snapshots, compact))
                    awaitClose { snapshots.storage.unregisterOnSharedPreferenceChangeListener(listener) }
                }
            }
            val snapshot by changes.collectAsState(widgetData(snapshots, compact))
            WidgetContent(snapshot, compact)
        }
    }
}

@Composable
private fun WidgetContent(data: WidgetSnapshot, compact: Boolean) {
    val accent = ColorProvider(Color(0xFF91F1CE))
    val foreground = ColorProvider(Color(0xFFF0FAF7))
    val muted = ColorProvider(Color(0xFFA6BFBB))
    Column(
        GlanceModifier.fillMaxSize()
            .background(Color(0xFF172628)).cornerRadius(20.dp)
            .clickable(actionStartActivity<MainActivity>()).padding(10.dp)
    ) {
        Row(GlanceModifier.fillMaxWidth()) {
            Text(if (compact) "Bateria R12" else "COLMI R12", GlanceModifier.defaultWeight(),
                style = TextStyle(color = accent, fontSize = 13.sp, fontWeight = FontWeight.Bold), maxLines = 1)
            Text(data.battery, style = TextStyle(color = accent, fontSize = 13.sp), maxLines = 1)
        }
        if (!compact) {
            Row(GlanceModifier.fillMaxWidth().padding(top = 4.dp)) {
                WidgetMetric("Passos", data.steps, GlanceModifier.defaultWeight(), muted, foreground)
                WidgetMetric("Batimentos", data.heart, GlanceModifier.defaultWeight(), muted, foreground)
            }
            Row(GlanceModifier.fillMaxWidth().padding(top = 4.dp)) {
                WidgetMetric("SpO₂", data.oxygen, GlanceModifier.defaultWeight(), muted, foreground)
                WidgetMetric("Sono", data.sleep, GlanceModifier.defaultWeight(), muted, foreground)
            }
        }
        Text(data.updated, style = TextStyle(color = muted, fontSize = 10.sp), maxLines = 1)
    }
}

@Composable
private fun WidgetMetric(title: String, value: String, modifier: GlanceModifier, muted: ColorProvider, foreground: ColorProvider) {
    Column(modifier) {
        Text(title, style = TextStyle(color = muted, fontSize = 10.sp), maxLines = 1)
        Text(value, style = TextStyle(color = foreground, fontSize = 12.sp), maxLines = 1)
    }
}

class RingSummaryWidget : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget get() = summaryWidget
}

class RingBatteryWidget : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget get() = batteryWidget
}
