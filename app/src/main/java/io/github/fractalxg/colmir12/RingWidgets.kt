package io.github.fractalxg.colmir12

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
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
    private val storage = context.getSharedPreferences("ring_snapshots", Context.MODE_PRIVATE)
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

private fun updateRingWidgets(context: Context) {
    val manager = AppWidgetManager.getInstance(context)
    val summary = manager.getAppWidgetIds(ComponentName(context, RingSummaryWidget::class.java))
    val compact = manager.getAppWidgetIds(ComponentName(context, RingBatteryWidget::class.java))
    if (summary.isNotEmpty()) manager.updateAppWidget(summary, widgetViews(context, false))
    if (compact.isNotEmpty()) manager.updateAppWidget(compact, widgetViews(context, true))
}

private fun widgetViews(context: Context, compact: Boolean): RemoteViews {
    val snapshots = RingSnapshots(context)
    val layout = if (compact) R.layout.widget_ring_battery else R.layout.widget_ring_summary
    val views = RemoteViews(context.packageName, layout)
    val intent = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
    views.setOnClickPendingIntent(R.id.widget_root,
        PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))

    val battery = snapshots.read("BATTERY")
    views.setTextViewText(R.id.widget_battery, battery?.text?.substringBefore(" · ") ?: "—")
    val updated = if (compact) battery else snapshots.lastReading
    views.setTextViewText(R.id.widget_updated, updated?.let {
        if (compact && it.text.endsWith("Carregando")) "Carregando · ${it.timeLabel()}"
        else if (it.isToday()) "Atualizado às ${it.timeLabel()}" else "Atualizado em ${it.dateLabel()}"
    } ?: "Abra o app para sincronizar")

    if (!compact) {
        val steps = snapshots.read("STEPS")
        val stepLabel = steps?.takeUnless { it.text.startsWith("Sem registros") }?.let {
            if (it.isToday()) it.text.lineSequence().first()
            else "${it.text.lineSequence().first()} · ${it.dateLabel()}"
        }
        val heart = snapshots.read("HEART")?.takeIf { it.isToday() && it.text.endsWith("bpm (última leitura)") }
            ?: snapshots.read("SYNC_HEART")
        val oxygen = snapshots.read("OXYGEN")?.takeIf { it.isToday() && it.text.endsWith("%") }
            ?: snapshots.read("SYNC_OXYGEN")
        views.setTextViewText(R.id.widget_steps, stepLabel ?: "—")
        views.setTextViewText(R.id.widget_heart, heart?.text?.substringBefore(" (") ?: "—")
        views.setTextViewText(R.id.widget_oxygen, oxygen?.text ?: "—")
        views.setTextViewText(R.id.widget_sleep, snapshots.read("SYNC_SLEEP")?.text ?: "—")
    }
    return views
}

class RingSummaryWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        manager.updateAppWidget(ids, widgetViews(context, false))
    }
}

class RingBatteryWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        manager.updateAppWidget(ids, widgetViews(context, true))
    }
}
