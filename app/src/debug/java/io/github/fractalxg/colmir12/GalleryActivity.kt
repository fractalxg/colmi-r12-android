package io.github.fractalxg.colmir12

import android.Manifest
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import kotlin.random.Random

/** Renders the production UI against fixed inputs without signing in, pairing or contacting any service. */
class GalleryActivity : ComponentActivity() {
    private var host: AppWidgetHost? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val screen = intent.getStringExtra("screen") ?: error("Missing gallery screen")
        val state = intent.getStringExtra("state") ?: error("Missing gallery state")
        if (screen.startsWith("widget-")) {
            showWidget(screen.removePrefix("widget-"), state)
            return
        }
        val fixture = GalleryFixture(screen, state)
        RingAppearance(this).apply {
            palette = if (state == "dark") RingPalette.AMEIXA else if (state == "light") RingPalette.LAVANDA else RingPalette.MENTA
            miniMetric = MiniMetric.BATTERY
        }
        enableEdgeToEdge()
        setContent {
            RingPanel(
                fixture.status, fixture.battery, fixture.connected, fixture.sections, fixture.devices,
                fixture.action("Buscar anéis"), fixture.action("Sincronizar agora", fixture.connected),
                fixture.action(if (state == "background") "Desativar sincronização em segundo plano" else "Sincronizar em segundo plano",
                    fixture.connected),
                if (state in setOf("measuring", "calibrating", "recognized", "live"))
                    fixture.action("Encerrar medição") else null,
                UpdateControls("0.8.12", if (state == "update") "v9.9.0" else null, false, {}, {}),
                fixture.dialog, fixture.motion, fixture.action("Iniciar leitura", !fixture.motion.active), {},
                initialSection = fixture.section, initiallyShowAppearance = screen == "appearance" || state in setOf("background", "update"),
                initialMetric = fixture.metric,
                initiallyAsk = state == "assistant",
                home = HomeState(null, if (state == "checkup") 68 else null, null,
                    if (state == "checkup") Reading.OXYGEN else null,
                    fixture.action(if (state == "checkup") "Cancelar check-up" else "Iniciar check-up", fixture.connected))
            )
        }
        if (screen == "sync-notification" && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) {
            getSystemService(android.app.NotificationManager::class.java).notify(41, ringSyncNotification(this))
        }
        val permissions = when (screen) {
            "permission-bluetooth" -> arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
            "permission-notifications" -> arrayOf(Manifest.permission.POST_NOTIFICATIONS)
            else -> return
        }
        if (permissions.any { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }) {
            window.decorView.post { requestPermissions(permissions, 1) }
        }
    }

    private fun showWidget(kind: String, state: String) {
        val manager = AppWidgetManager.getInstance(this)
        val widgetHost = AppWidgetHost(this, 724)
        host = widgetHost
        val (receiver, width, height) = when (kind) {
            "mini" -> Triple(RingMiniWidget::class.java, 72, 72)
            "battery" -> Triple(RingBatteryWidget::class.java, 170, 62)
            "summary" -> Triple(RingSummaryWidget::class.java, 320, 156)
            else -> error("Unknown widget: $kind")
        }
        val snapshots = RingSnapshots(this)
        val fixtureTime = 1733402760000L
        snapshots.storage.edit().clear().apply {
            if (state != "empty") {
                putString("BATTERY", if (state == "charging") "74% · Carregando" else "74% · Fora da carga")
                putString("STEPS", "6.240 passos")
                putString("SYNC_HEART", "63 bpm")
                putString("SYNC_OXYGEN", "96–99%")
                putString("SYNC_SLEEP", "7h 32min")
                putLong("BATTERY_time", fixtureTime)
                putLong("STEPS_time", fixtureTime)
                putLong("SYNC_HEART_time", fixtureTime)
                putLong("last_reading", fixtureTime)
            }
        }.commit()
        RingAppearance(this).apply {
            palette = RingPalette.LAVANDA
            miniMetric = MiniMetric.BATTERY
        }
        val id = widgetHost.allocateAppWidgetId()
        val options = Bundle().apply {
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, width)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, width)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, height)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, height)
        }
        check(manager.bindAppWidgetIdIfAllowed(id, ComponentName(this, receiver), options)) {
            "Use adb shell appwidget grantbind --package $packageName"
        }
        val widget = widgetHost.createView(this, id, checkNotNull(manager.getAppWidgetInfo(id)))
        val density = resources.displayMetrics.density
        val frame = FrameLayout(this).apply { setBackgroundColor(android.graphics.Color.rgb(247, 242, 251)) }
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = android.view.Gravity.CENTER
            addView(widget, (width * density).toInt(), (height * density).toInt())
        }
        frame.addView(container, FrameLayout.LayoutParams(-1, -1))
        setContentView(frame)
        widgetHost.startListening()
        updateRingWidgets(this)
    }

    override fun onDestroy() {
        host?.stopListening()
        host?.deleteHost()
        super.onDestroy()
    }
}

private class GalleryFixture(screen: String, state: String) {
    private val random = Random(724)
    private val date = "05/12/2024"
    private val empty = state == "empty"
    val connected = state !in setOf("unpaired", "searching", "found", "not-found", "scan-error")
    val battery = if (!connected || empty) null else if (state == "charging") "74% · Carregando" else "74% · Fora da carga"
    val status = when (state) {
        "unpaired" -> "Nenhum anel selecionado."
        "searching" -> "Buscando anéis próximos…"
        "found" -> "Selecione um anel já conectado."
        "not-found" -> "Nenhum anel encontrado."
        "scan-error" -> "Falha ao buscar anéis (2). Tente novamente."
        "checkup" -> "Mantenha o anel firme no dedo durante a medição."
        "syncing" -> "Sincronizando batimentos de hoje…"
        "measuring" -> "Mantenha o anel firme no dedo durante a medição."
        "connection-error" -> "O anel não respondeu. Desconecte-o do QRing e tente novamente."
        else -> "COLMI R12 selecionado."
    }
    val devices = if (state == "found") listOf(action("Usar COLMI R12 · Conectado"), action("Buscar outros anéis")) else emptyList()
    private val sleep = SleepChartData("04/12/2024 · 23:01 → $date · 06:33",
        listOf(2 to 44, 3 to 86, 2 to 152, 4 to 76, 5 to 8, 2 to 86))
    private val readings = mapOf(
        Reading.BATTERY to (battery ?: "Sem leitura"),
        Reading.HEART to "68 bpm (última leitura)",
        Reading.OXYGEN to "98%",
        Reading.STEPS to "6.240 passos\n4,31 km · 186,2 kcal estimadas",
        Reading.SLEEP to "05/12 · 7h 24min de sono\nLeve 4h 42min · Profundo 1h 26min\nREM 1h 16min · Acordado 8min",
        Reading.HEART_HISTORY to "65 bpm · última leitura\n58–78 bpm · 8 amostras",
        Reading.OXYGEN_HISTORY to "05/12 · 96–99% · 8 h com registros",
        Reading.HRV to "42 ms · última leitura\n36–51 ms · 8 amostras",
        Reading.STRESS to "31/100 · última leitura\n22–41/100 · 8 amostras",
        Reading.WORKOUT to "Caminhada · 24min 18s\n05/12 às 07:15\nBPM médio 102 · Pico 124",
        Reading.HR_SETTING to "A cada 10 min",
        Reading.OXYGEN_SETTING to "Ativada",
        Reading.STRESS_SETTING to "Desativada"
    )
    private val series = listOf(Reading.HEART_HISTORY, Reading.STEPS, Reading.OXYGEN_HISTORY, Reading.HRV,
        Reading.STRESS, Reading.BATTERY).associateWith { reading ->
        (0 until 8).joinToString("\n") { hour ->
            val value = when (reading) {
                Reading.STEPS -> "${random.nextInt(40, 720)} passos"
                Reading.OXYGEN_HISTORY -> "${random.nextInt(95, 98)}–99%"
                Reading.HRV -> "${random.nextInt(34, 52)} ms"
                Reading.STRESS -> "${random.nextInt(22, 42)}/100"
                Reading.BATTERY -> "${82 - hour}% · Fora da carga"
                else -> "${random.nextInt(58, 79)} bpm"
            }
            "0$hour:00 · $value"
        }
    }
    val section = when (screen) {
        "live", "oxygen" -> "Medições ao vivo"
        "activity", "sleep" -> "Atividade e descanso"
        "history", "history-oxygen", "history-hrv", "history-stress" -> "Histórico do anel"
        "workouts" -> "Treinos"
        "auto", "auto-oxygen", "auto-stress" -> "Coleta automática"
        "device", "accelerometer" -> "Dispositivo"
        "gestures" -> "Gestos e toque"
        "inactivity" -> INACTIVITY_SECTION
        else -> null
    }
    val metric = when (screen) {
        "oxygen" -> Reading.OXYGEN.title
        "sleep" -> Reading.SLEEP.title
        "history-oxygen" -> Reading.OXYGEN_HISTORY.title
        "history-hrv" -> Reading.HRV.title
        "history-stress" -> Reading.STRESS.title
        "auto-oxygen" -> Reading.OXYGEN_SETTING.title
        "auto-stress" -> Reading.STRESS_SETTING.title
        "accelerometer" -> "accelerometer-live"
        else -> null
    }
    val sections = ringSections.map { (title, metrics) ->
        PanelSection(title, metrics.map { reading ->
            val value = if (state == "measuring") when (reading) {
                Reading.HEART -> "Medindo · 68 bpm"
                Reading.OXYGEN -> "Medindo · 98%"
                Reading.WORKOUT -> "Caminhada · 102 bpm"
                else -> readings[reading] ?: "Sem leitura"
            } else readings[reading] ?: "Sem leitura"
            PanelMetric(reading.title, if (empty) "Sem leitura" else value, action(reading.label, connected),
                when (reading) {
                    Reading.WORKOUT -> action("Ver sessões salvas")
                    in series.keys, Reading.SLEEP -> action("Histórico salvo")
                    else -> null
                }, sleep.takeIf { !empty && reading == Reading.SLEEP },
                if (empty) null else readingChart(reading.name, series[reading] ?: value, date))
        })
    } + PanelSection(INACTIVITY_SECTION, listOf(PanelMetric("Ocorrências da sincronização",
        "Consultas sem resposta, respostas vazias e leituras com o anel carregando.",
        action("Ver ocorrências por data", connected), null)))
    val motion = MotionLab().apply {
        if (screen in setOf("gestures", "accelerometer") && state in setOf("live", "calibrating", "recognized", "touch")) {
            val first = 20_000L
            start()
            repeat(12) { index -> sample(34, 62, 800, first + index * 1000L) }
            if (state in setOf("calibrating", "recognized")) {
                calibrate(first + 12_000)
                if (state == "recognized") {
                    repeat(15) { index ->
                        val x = if (index in 7..9 || index >= 13) 140 else 34
                        sample(x, 62, 800, first + (12 + index) * 1000L)
                    }
                    sample(34, 62, 800, first + 28_000L)
                    sample(150, 62, 800, first + 29_000L)
                }
            } else {
                repeat(8) { index -> sample(35 + index * 15, 62 - index * 7, 780 + index * 5, first + (12 + index) * 1000L) }
            }
            if (state == "touch") {
                touchEnabled = true
                recordTouch("COLMI R12 (simulado)", "MEDIA_NEXT")
            }
        }
    }

    private fun choice(title: String, vararg labels: String) = PanelDialog.Choice(title, labels.toList()) {}
    private fun detail(title: String, body: String, reading: Reading? = null) =
        PanelDialog.History(title, body, emptyMap(), 1, listOf(sleep).filter { reading == Reading.SLEEP },
            reading?.let { readingChart(it.name, body, date) })

    val dialog = when (screen) {
        "query-day" -> choice("Dia da consulta", "Hoje", "Ontem", "03/12", "02/12")
        "archive-picker" -> choice("Histórico salvo · Bateria", date, "04/12/2024", "03/12/2024")
        "archive-empty" -> detail("Bateria", "Nenhum registro salvo. Sincronize com o anel para importar os dias disponíveis.")
        "inactivity-picker" -> choice("Inatividade · selecione a data", date, "04/12/2024")
        "inactivity-detail" -> detail("Inatividade · $date", if (empty)
            "Nenhuma ocorrência registrada nas sincronizações desta versão."
            else "09:15 · Sono · Sem resposta\n09:15 · Estresse · Resposta sem dados\n09:15 · Bateria · 74% · Carregando")
        "activity-detail" -> detail("Atividade · $date", if (empty) "Sem registros nesse dia" else series.getValue(Reading.STEPS), Reading.STEPS)
        "sleep-detail" -> detail("Sono · $date", "23:01 · Leve\n23:45 · Profundo\n01:11 · Leve\n03:43 · REM\n04:59 · Acordado", Reading.SLEEP)
        "heart-detail" -> detail("Batimentos · $date", if (empty) "Sem registros nesse dia" else series.getValue(Reading.HEART_HISTORY), Reading.HEART_HISTORY)
        "oxygen-detail" -> detail("Histórico de oxigênio no sangue", if (empty) "Sem registros armazenados" else series.getValue(Reading.OXYGEN_HISTORY), Reading.OXYGEN_HISTORY)
        "stress-detail" -> detail("Estresse · $date", if (empty) "Sem registros nesse dia" else series.getValue(Reading.STRESS), Reading.STRESS)
        "hrv-detail" -> detail("Variação entre batimentos · $date", if (empty) "Sem registros nesse dia" else series.getValue(Reading.HRV), Reading.HRV)
        "battery-detail" -> detail("Bateria · $date", series.getValue(Reading.BATTERY), Reading.BATTERY)
        "workout-mode" -> choice("Modalidade do treino", "Caminhada", "Corrida", "Ciclismo", "Outro")
        "workout-picker" -> if (empty) detail("Sessões salvas", "Inicie um treino neste app para registrar a sessão.")
            else choice("Sessões salvas", "Caminhada · 24min 18s · 05/12 às 07:15")
        "workout-detail" -> detail("Treino", readings.getValue(Reading.WORKOUT), Reading.WORKOUT)
        "settings-heart" -> choice("Batimentos automáticos · A cada 10 min", "Desativar", "A cada 5 min", "A cada 10 min", "A cada 15 min", "A cada 20 min", "A cada 30 min", "A cada 45 min", "A cada 60 min")
        "settings-oxygen" -> choice("Medição automática de oxigênio · Ativada", "Desativar", "Ativar")
        "settings-stress" -> choice("Estresse automático · Desativada", "Desativar", "Ativar")
        else -> null
    }

    fun action(label: String, enabled: Boolean = true) = PanelAction(label, enabled) {}
}
