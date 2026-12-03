package io.github.fractalxg.colmir12

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.time.LocalDate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject

internal class RingArchive(context: Context) :
    SQLiteOpenHelper(context.applicationContext, "ring_archive.db", null, 2) {
    companion object {
        private val changes = MutableStateFlow(0L)
        val revision = changes.asStateFlow()
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE history (ring TEXT, metric TEXT, day TEXT, record TEXT NOT NULL, coverage INTEGER NOT NULL, PRIMARY KEY (ring, metric, day))")
        createBattery(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) createBattery(db)
    }

    private fun createBattery(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE battery (ring TEXT, day TEXT, time INTEGER, reading TEXT NOT NULL, PRIMARY KEY (ring, day, time))")
    }

    fun saveBattery(ring: String, time: Long, reading: String) {
        if ((reading.substringBefore('%').trim().toIntOrNull() ?: -1) !in 0..100) return
        val day = java.time.Instant.ofEpochMilli(time).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
        val values = ContentValues().apply {
            put("ring", ring)
            put("day", day.toString())
            put("time", time)
            put("reading", reading)
        }
        writableDatabase.insertWithOnConflict("battery", null, values, SQLiteDatabase.CONFLICT_REPLACE)
        changes.update { it + 1 }
    }

    fun inactivity(ring: String, now: Long = System.currentTimeMillis()): List<String> {
        val horizon = now - 7 * 24 * 60 * 60 * 1000L
        val times = readableDatabase.rawQuery(
            "SELECT time FROM battery WHERE ring=? AND time>=? ORDER BY time",
            arrayOf(ring, horizon.toString())
        ).use { cursor -> buildList { while (cursor.moveToNext()) add(cursor.getLong(0)) } }
        return (times + now).zipWithNext().filter { (start, end) -> end - start >= 10 * 60_000L }
            .asReversed().map { (start, end) ->
                val first = SavedReading("", start)
                val last = SavedReading("", end)
                val until = if (end == now) "agora" else "${last.dateLabel()} ${last.timeLabel()}"
                "${first.dateLabel()} ${first.timeLabel()} → $until · ${(end - start) / 60_000L} min sem retorno"
            }
    }

    private fun batteryHistory(ring: String, date: String, title: String): PanelDialog.History? {
        val body = readableDatabase.query("battery", arrayOf("time", "reading"), "ring=? AND day=?",
            arrayOf(ring, date), null, null, "time DESC").use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val text = cursor.getString(1)
                    val status = text.substringAfter(" · ", "Estado de carga desconhecido")
                    add("${SavedReading("", cursor.getLong(0)).timeLabel()} · ${text.substringBefore(" · ")} · $status")
                }
            }.joinToString("\n")
        }
        if (body.isBlank()) return null
        return PanelDialog.History(title, body, emptyMap(), 1, chart = readingChart("BATTERY", body, LocalDate.parse(date).format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy"))))
    }

    fun save(ring: String?, metric: String, offset: Int, body: String, sleep: SleepChartData? = null) {
        if (ring == null || body.isBlank() || body.startsWith("Sem registros")) return
        val day = LocalDate.now().minusDays(offset.toLong())
        val record = JSONObject().put("body", body)
        if (sleep != null) {
            record.put("interval", sleep.interval)
            record.put("segments", JSONArray().apply {
                sleep.segments.forEach { (stage, minutes) -> put(JSONArray().put(stage).put(minutes)) }
            })
        }
        val coverage = sleep?.segments?.sumOf { it.second } ?: body.lineSequence().count { it.firstOrNull()?.isDigit() == true && it.getOrNull(2) == ':' }
        val values = ContentValues().apply {
            put("ring", ring)
            put("metric", metric)
            put("day", day.toString())
            put("record", record.toString())
            put("coverage", coverage)
        }
        val db = writableDatabase
        db.beginTransaction()
        try {
            val updated = db.update("history", values, "ring=? AND metric=? AND day=? AND coverage<=?",
                arrayOf(ring, metric, day.toString(), coverage.toString()))
            if (updated == 0) db.insertWithOnConflict("history", null, values, SQLiteDatabase.CONFLICT_IGNORE)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        changes.update { it + 1 }
    }

    fun latest(ring: String, metric: String): PanelDialog.History? {
        if (metric == "BATTERY") return dates(ring, metric).firstOrNull()?.let { batteryHistory(ring, it, "Bateria") }
        val date = readableDatabase.query("history", arrayOf("day"), "ring=? AND metric=?",
            arrayOf(ring, metric), null, null, "day DESC", "1").use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else return null
        }
        return read(ring, metric, date, date)
    }

    fun dates(ring: String, metric: String): List<String> {
        if (metric == "BATTERY") return readableDatabase.rawQuery("SELECT DISTINCT day FROM battery WHERE ring=? ORDER BY day DESC", arrayOf(ring)).use { cursor ->
            buildList { while (cursor.moveToNext()) add(cursor.getString(0)) }
        }
        return readableDatabase.query("history", arrayOf("day"), "ring=? AND metric=?", arrayOf(ring, metric),
            null, null, "day DESC").use { cursor ->
            buildList { while (cursor.moveToNext()) add(cursor.getString(0)) }
        }
    }

    fun read(ring: String, metric: String, date: String, title: String): PanelDialog.History? {
        if (metric == "BATTERY") return batteryHistory(ring, date, title)
        val record = readableDatabase.query("history", arrayOf("record"), "ring=? AND metric=? AND day=?",
            arrayOf(ring, metric, date), null, null, null).use { cursor ->
            if (!cursor.moveToFirst()) return null
            JSONObject(cursor.getString(0))
        }
        val segments = record.optJSONArray("segments")
        val sleep = if (segments == null) emptyList() else listOf(SleepChartData(record.getString("interval"),
            (0 until segments.length()).map { index ->
                val pair = segments.getJSONArray(index)
                pair.getInt(0) to pair.getInt(1)
            }))
        val body = record.getString("body")
        val label = LocalDate.parse(date).format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy"))
        return PanelDialog.History(title, body, emptyMap(), 1, sleep, readingChart(metric, body, label))
    }
}
