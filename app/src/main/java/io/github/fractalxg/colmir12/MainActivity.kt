package io.github.fractalxg.colmir12

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.*
import android.bluetooth.le.*
import android.content.pm.PackageManager
import android.os.*
import java.util.UUID
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import org.json.JSONArray
import org.json.JSONObject
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf

@SuppressLint("MissingPermission")
class MainActivity : ComponentActivity() {
    private val handler = Handler(Looper.getMainLooper())
    private val bluetooth by lazy { getSystemService(BluetoothManager::class.java) }
    private val adapter by lazy { bluetooth.adapter }
    private val serviceId = UUID.fromString("6e40fff0-b5a3-f393-e0a9-e50e24dcca9e")
    private val writeId = UUID.fromString("6e400002-b5a3-f393-e0a9-e50e24dcca9e")
    private val notifyId = UUID.fromString("6e400003-b5a3-f393-e0a9-e50e24dcca9e")
    private val cccdId = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    private var scanner by mutableStateOf<BluetoothLeScanner?>(null)
    private var link by mutableStateOf<BluetoothGatt?>(null)
    private val bigService = UUID.fromString("de5bf728-d711-4e47-af26-65e3012a5dc7")
    private val bigWrite = UUID.fromString("de5bf72a-d711-4e47-af26-65e3012a5dc7")
    private val bigNotify = UUID.fromString("de5bf729-d711-4e47-af26-65e3012a5dc7")

    private enum class Reading(val title: String, val label: String, val command: Int, val big: Boolean = false) {
        BATTERY("Bateria", "Consultar bateria", 0x03),
        HEART("Frequência cardíaca", "Medir batimentos", 0x69),
        OXYGEN("Oxigênio no sangue", "Medir oxigênio", 0x69),
        STEPS("Atividade diária", "Consultar atividade", 0x43),
        HEART_HISTORY("Batimentos de hoje", "Ler histórico", 0x15),
        OXYGEN_HISTORY("Histórico de oxigênio no sangue", "Ler histórico", 0x2A, true),
        SLEEP("Sono", "Ler noites registradas", 0x27, true),
        STRESS("Estresse de hoje", "Ler histórico", 0x37),
        HRV("Variação entre batimentos de hoje", "Ler histórico", 0x39),
        HR_SETTING("Batimentos automáticos", "Consultar e ajustar", 0x16),
        OXYGEN_SETTING("Medição automática de oxigênio", "Consultar e ajustar", 0x2C),
        STRESS_SETTING("Estresse automático", "Consultar e ajustar", 0x36),
        WORKOUT("Treinos", "Iniciar treino", 0x69),
        MOTION("Acelerômetro", "Ler movimento", 0xA1)
    }
    private var reading = Reading.BATTERY
    private var dayOffset = 0
    private var detailsRequested = false
    private var pendingSetting: Int? = null
    private var settingReadBack = false
    private var workoutMode = ""
    private var workoutStart = 0L
    private var workoutSum = 0L
    private var workoutCount = 0
    private var workoutPeak = 0
    private val workoutKeepAlive = Runnable { renewWorkout() }
    private val sleepCharts = mutableListOf<SleepChartData>()
    private val sleepDetails = mutableListOf<String>()
    private val steps = StepRecords()
    private val pulseHistory = SampleHistory(6, 288)
    private val wellnessHistory = SampleHistory(3, 48)
    private var frames = BigDataFrames(0)
    private val values = mutableStateMapOf<Reading, String>()
    private var selected by mutableStateOf<BluetoothDevice?>(null)
    private var backgroundEnabled by mutableStateOf(false)
    private var dialog by mutableStateOf<PanelDialog?>(null)
    private var availableRelease by mutableStateOf<String?>(null)
    private val ringOptions = mutableStateListOf<PanelAction>()
    private val archive by lazy { RingArchive(this) }
    private val snapshots by lazy { RingSnapshots(this) }
    private val pending = ArrayDeque<Reading>()
    private var autoSync by mutableStateOf(false)
    private var syncSuccess = 0
    private var syncFailures = 0
    private var visible = false
    private var lastSyncAttempt = -300_000L
    private val runNext = Runnable { nextReading() }
    private val refreshPanel = object : Runnable {
        override fun run() {
            if (!visible) return
            val remaining = 300_000L - (SystemClock.elapsedRealtime() - lastSyncAttempt)
            if (remaining <= 0) startSync()
            handler.postDelayed(this, if (remaining > 0) remaining else 300_000L)
        }
    }
    private var lastMotion: String? = null
    private val motionLab = MotionLab()
    private var historyResponse = StringBuilder()
    private var lastBpm: Int? = null
    private var heartStarted = false
    private var heartStopping = false
    private var canStopMeasurement by mutableStateOf(false)
    private var showStopMeasurement by mutableStateOf(false)
    private var stopLabel by mutableStateOf("Encerrar medição")
    private val devices = mutableSetOf<String>()
    private var status by mutableStateOf("Aproxime o anel para começar.")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        restoreRing()
        showSavedReadings()
        backgroundEnabled = snapshots.backgroundEnabled
        setContent {
            val ready = selected != null && link == null && scanner == null && !autoSync
            val archiveRevision by RingArchive.revision.collectAsState()
            val ringAddress = selected?.address
            val archived = remember(ringAddress, archiveRevision) {
                ringAddress?.let { address ->
                    listOf(Reading.SLEEP, Reading.STEPS, Reading.HEART_HISTORY, Reading.OXYGEN_HISTORY,
                        Reading.HRV, Reading.STRESS, Reading.BATTERY).associateWith { archive.latest(address, it.name) }
                }.orEmpty()
            }
            val groups = listOf(
                "Medições ao vivo" to listOf(Reading.HEART, Reading.OXYGEN),
                "Atividade e descanso" to listOf(Reading.STEPS, Reading.SLEEP),
                "Histórico do anel" to listOf(Reading.HEART_HISTORY, Reading.OXYGEN_HISTORY, Reading.HRV, Reading.STRESS),
                "Treinos" to listOf(Reading.WORKOUT),
                "Coleta automática" to listOf(Reading.HR_SETTING, Reading.OXYGEN_SETTING, Reading.STRESS_SETTING),
                "Dispositivo" to listOf(Reading.BATTERY),
                "Gestos e toque" to emptyList<Reading>()
            ).map { (title, metrics) ->
                PanelSection(title, metrics.map { metric ->
                    PanelMetric(metric.title, values[metric] ?: "Sem leitura",
                        PanelAction(metric.label, ready) { runMetric(metric) },
                        when (metric) {
                            Reading.WORKOUT -> PanelAction("Ver sessões salvas", true) { showWorkouts() }
                            Reading.STEPS, Reading.SLEEP, Reading.HEART_HISTORY, Reading.OXYGEN_HISTORY,
                            Reading.HRV, Reading.STRESS, Reading.BATTERY -> PanelAction("Histórico salvo", selected != null) { showArchive(metric) }
                            else -> null
                        }, archived[metric]?.sleep?.firstOrNull(),
                        archived[metric]?.chart ?: readingChart(metric.name, values[metric].orEmpty(),
                            snapshots.read(metric.name)?.takeIf { it.text == values[metric] }?.let {
                                "${it.dateLabel()} ${it.timeLabel()}"
                            }))
                })
            }
            val inactivity = PanelSection("Inatividade", listOf(PanelMetric(
                "Ocorrências da sincronização",
                "Consultas sem resposta, respostas vazias e leituras com o anel carregando.",
                PanelAction("Ver ocorrências por data", ringAddress != null) {
                    ringAddress?.let { showInactivity(it) }
                },
                null
            )))
            RingPanel(
                status, values[Reading.BATTERY], selected != null, groups + inactivity, ringOptions.toList(),
                PanelAction("Buscar anéis", link == null && scanner == null && !autoSync) { startScan() },
                PanelAction(if (autoSync) "Parar sincronização" else "Sincronizar agora", ready || autoSync) {
                    if (autoSync) cancelSync() else startSync()
                },
                PanelAction(if (backgroundEnabled) "Desativar sincronização em segundo plano" else "Sincronizar em segundo plano",
                    selected != null || backgroundEnabled) { toggleBackgroundSync() },
                if (showStopMeasurement) PanelAction(stopLabel, canStopMeasurement) { stopHeart() } else null,
                availableRelease?.let { tag -> PanelAction("Ver atualização $tag", true) {
                    startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,
                        android.net.Uri.parse("https://github.com/fractalxg/colmi-r12-android/releases/tag/$tag")))
                } },
                dialog, motionLab, PanelAction("Iniciar leitura", ready) { runMetric(Reading.MOTION) },
                onDismiss = { dialog = null }
            )
        }
        checkRelease()
    }

    private fun checkRelease() {
        val installed = packageManager.getPackageInfo(packageName, 0).versionName ?: return
        Thread({
            val release = latestRingRelease(installed)
            if (release != null) handler.post {
                if (!isDestroyed) availableRelease = release
            }
        }, "colmi-release-check").start()
    }

    private fun showInactivity(ring: String) {
        val dates = archive.inactivityDates(ring)
        if (dates.isEmpty()) {
            historyDialog("Inatividade", "Nenhuma ocorrência registrada nas sincronizações desta versão.")
            return
        }
        val labels = dates.map { LocalDate.parse(it).format(DateTimeFormatter.ofPattern("dd/MM/yyyy")) }
        dialog = PanelDialog.Choice("Inatividade · selecione a data", labels) { index ->
            historyDialog("Inatividade · ${labels[index]}", archive.inactivity(ring, dates[index]))
        }
    }

    private fun showArchive(metric: Reading) {
        val ring = snapshots.address ?: return
        val dates = archive.dates(ring, metric.name)
        val title = metric.title.substringBefore(" de hoje")
        if (dates.isEmpty()) {
            historyDialog(title, "Nenhum registro salvo. Sincronize com o anel para importar os dias disponíveis.")
            return
        }
        val formatter = DateTimeFormatter.ofPattern("dd/MM/yyyy")
        val labels = dates.map { LocalDate.parse(it).format(formatter) }
        dialog = PanelDialog.Choice("Histórico salvo · $title", labels) { index ->
            dialog = archive.read(ring, metric.name, dates[index], "$title · ${labels[index]}")
        }
    }

    private fun runMetric(metric: Reading) {
        val ring = selected ?: return
        if (link != null) return
        when (metric) {
            Reading.WORKOUT -> chooseWorkout(ring)
            Reading.STEPS, Reading.HEART_HISTORY, Reading.STRESS, Reading.HRV -> chooseHistoryDay(ring, metric)
            Reading.SLEEP, Reading.OXYGEN_HISTORY -> connect(ring, metric, details = true)
            else -> connect(ring, metric)
        }
    }

    private fun toggleBackgroundSync() {
        if (snapshots.backgroundEnabled) {
            snapshots.backgroundEnabled = false
            backgroundEnabled = false
            stopService(android.content.Intent(this, RingSyncService::class.java))
        } else if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 2)
        } else enableBackgroundSync()
    }

    private fun enableBackgroundSync() {
        if (selected == null) return
        if (requiredPermissions().any { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }) {
            status = "Autorize o Bluetooth em Buscar anéis."
            return
        }
        snapshots.backgroundEnabled = true
        backgroundEnabled = true
        startForegroundService(android.content.Intent(this, RingSyncService::class.java))
    }

    private fun chooseHistoryDay(ring: BluetoothDevice, metric: Reading) {
        val formatter = DateTimeFormatter.ofPattern("dd/MM")
        val dates = (0L..6L).map { LocalDate.now().minusDays(it).format(formatter) }.toTypedArray()
        dates[0] = "Hoje · ${dates[0]}"
        dialog = PanelDialog.Choice("Dia da consulta", dates.toList()) { position ->
            connect(ring, metric, position, details = true)
        }
    }

    private fun historyDate(): String =
        LocalDate.now().minusDays(dayOffset.toLong()).format(DateTimeFormatter.ofPattern("dd/MM"))

    private fun clockLabel(minutes: Int): String =
        String.format(java.util.Locale.ROOT, "%02d:%02d", minutes / 60, minutes % 60)

    private fun historyDialog(title: String, body: String, points: Map<Int, Int> = emptyMap(), lastSlot: Int = 1) {
        dialog = PanelDialog.History(title, body, points, lastSlot,
            chart = if (points.isNotEmpty()) readingChart(reading.name, body, LocalDate.now().minusDays(dayOffset.toLong()).format(DateTimeFormatter.ofPattern("dd/MM/yyyy"))) else null)
    }

    private fun settingsPacket(): ByteArray {
        val value = pendingSetting ?: return colmiPacket(reading.command, 1)
        return if (reading == Reading.HR_SETTING) colmiPacket(reading.command, 2, if (value == 0) 2 else 1, value)
        else colmiPacket(reading.command, 2, value)
    }

    private fun showSetting(bytes: ByteArray) {
        if (bytes.unsigned(1) != 1) return
        val enabled = bytes.unsigned(2)
        if (enabled !in 0..2) return
        val metric = reading
        val current = if (enabled != 1) 0 else if (metric == Reading.HR_SETTING) bytes.unsigned(3) else 1
        if (enabled == 1 && current == 0) return
        val desired = pendingSetting
        val text = when {
            current == 0 -> "Desativada"
            metric == Reading.HR_SETTING -> "A cada $current min"
            else -> "Ativada"
        }
        finishReading(if (desired == null) "Configuração consultada."
            else if (current == desired) "Configuração salva no anel."
            else "O anel retornou um valor diferente do solicitado.", text)
        val ring = selected ?: return
        if (desired != null || !visible) return
        val options = if (metric == Reading.HR_SETTING) intArrayOf(0, 5, 10, 15, 20, 30, 45, 60) else intArrayOf(0, 1)
        val titles = options.map { value ->
            when {
                value == 0 -> "Desativar"
                metric == Reading.HR_SETTING -> "A cada $value min"
                else -> "Ativar"
            }
        }.toTypedArray()
        dialog = PanelDialog.Choice("${metric.title} · $text", titles.toList()) { index ->
            if (link == null) connect(ring, metric, setting = options[index])
        }
    }

    private fun chooseWorkout(ring: BluetoothDevice) {
        val modes = arrayOf("Caminhada", "Corrida", "Ciclismo", "Outro")
        dialog = PanelDialog.Choice("Modalidade do treino", modes.toList()) { index ->
            workoutMode = modes[index]
            workoutStart = 0L
            connect(ring, Reading.WORKOUT)
        }
    }

    private fun renewWorkout() {
        val gatt = link ?: return
        if (reading != Reading.WORKOUT || !heartStarted || heartStopping) return
        writePacket(gatt, colmiPacket(0x1E, 3))
        handler.postDelayed(workoutKeepAlive, 60_000)
    }

    private fun saveWorkout(): String? {
        if (workoutStart == 0L) return null
        val seconds = (SystemClock.elapsedRealtime() - workoutStart) / 1000L
        workoutStart = 0
        val session = JSONObject().put("mode", workoutMode).put("seconds", seconds)
            .put("time", System.currentTimeMillis() - seconds * 1000L)
        if (workoutCount > 0) session.put("average", workoutSum / workoutCount).put("peak", workoutPeak)
        val prior = snapshots.workouts()
        val updated = JSONArray().put(session)
        for (index in 0 until prior.length()) updated.put(prior.getJSONObject(index))
        snapshots.saveWorkouts(updated)
        return workoutText(session)
    }

    private fun workoutText(session: JSONObject): String {
        val seconds = session.optLong("seconds")
        val duration = if (seconds < 60) "${seconds}s" else "${seconds / 60}min ${seconds % 60}s"
        val time = SavedReading("", session.optLong("time"))
        val heart = if (session.has("average"))
            "\nBPM médio ${session.optInt("average")} · Pico ${session.optInt("peak")}" else "\nSem batimentos registrados"
        return "${session.optString("mode")} · $duration\n${time.dateLabel()} às ${time.timeLabel()}$heart"
    }

    private fun showWorkouts() {
        val entries = snapshots.workouts()
        val session = (0 until entries.length()).map { workoutText(entries.getJSONObject(it)) }
        if (session.isEmpty()) {
            historyDialog("Sessões salvas", "Inicie um treino neste app para registrar a sessão.")
        } else {
            dialog = PanelDialog.Choice("Sessões salvas", session.map { it.lineSequence().take(2).joinToString(" · ") }) { index ->
                val body = session[index]
                dialog = PanelDialog.History("Treino", body, emptyMap(), 1, chart = readingChart("WORKOUT", body))
            }
        }
    }

    private fun restoreRing() {
        val address = snapshots.address ?: return
        if (!BluetoothAdapter.checkBluetoothAddress(address)) return
        selected = adapter?.getRemoteDevice(address)
        if (selected != null) status = "${snapshots.ringName} selecionado."
    }

    private fun showSavedReadings() {
        for (metric in Reading.entries) {
            val saved = snapshots.read(metric.name)
            values[metric] = if (saved == null) "Sem leitura"
            else if (metric == Reading.STEPS && !saved.isToday()) "${saved.text}\nConsulta de ${saved.dateLabel()}"
            else saved.text
        }
    }

    private fun startSync() {
        if (!visible || selected == null || link != null || scanner != null || autoSync) return
        if (requiredPermissions().any { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }) {
            status = "Autorize o Bluetooth em Buscar anéis para sincronizar."
            return
        }
        if (adapter?.isEnabled != true) {
            status = "Ative o Bluetooth para sincronizar."
            return
        }
        lastSyncAttempt = SystemClock.elapsedRealtime()
        pending.addAll(listOf(Reading.BATTERY, Reading.STEPS, Reading.HEART_HISTORY, Reading.OXYGEN_HISTORY,
            Reading.SLEEP, Reading.STRESS, Reading.HRV))
        syncSuccess = 0
        syncFailures = 0
        autoSync = true
        nextReading()
    }

    private fun nextReading() {
        val ring = selected
        if (!visible || !autoSync || ring == null) return
        val metric = pending.removeFirstOrNull()
        if (metric == null) {
            autoSync = false
            status = if (syncFailures == 0) "Sincronização concluída." else "$syncSuccess consultas recebidas · $syncFailures sem resposta."
        } else connect(ring, metric)
    }

    private fun cancelSync() {
        if (!autoSync) return
        autoSync = false
        pending.clear()
        handler.removeCallbacks(runNext)
        finishReading("Sincronização interrompida.")
    }

    private fun requiredPermissions() = if (Build.VERSION.SDK_INT >= 31)
        arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)

    private fun startScan(forceBle: Boolean = false) {
        val permissions = requiredPermissions()
        if (permissions.any { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }) {
            requestPermissions(permissions, 1)
            return
        }
        devices.clear()
        ringOptions.clear()
        if (!forceBle) {
            addConnectedRings()
            if (devices.isNotEmpty()) {
                status = "Selecione um anel já conectado."
                ringOptions.add(PanelAction("Buscar outros anéis", true) { startScan(forceBle = true) })
                return
            }
        }
        val activeScanner = adapter?.bluetoothLeScanner
        if (activeScanner == null) {
            status = "Ative o Bluetooth e tente novamente."
            return
        }
        devices.clear()
        ringOptions.clear()
        status = "Buscando anéis próximos…"
        addKnownRings()
                scanner = activeScanner
        addKnownRings()
        activeScanner.startScan(scanCallback)
        handler.postDelayed(scanTimeout, 8000)
    }

    private val scanTimeout = Runnable {
        stopScan()
        status = if (devices.isEmpty()) "Nenhum anel encontrado." else "Selecione seu anel."
    }

    private fun stopScan() {
        handler.removeCallbacks(scanTimeout)
        scanner?.stopScan(scanCallback)
        scanner = null
    }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            if (scanner == null) return
            val device = result.device
            val name = result.scanRecord?.deviceName ?: device.name
            val hasService = result.scanRecord?.serviceUuids?.any { it.uuid == serviceId } == true
            addRingOption(device, name, hasService, null)
        }

        override fun onScanFailed(errorCode: Int) {
            stopScan()
            status = "Falha ao buscar anéis ($errorCode). Tente novamente."
        }
    }

    private fun addKnownRings() {
        if (requiredPermissions().any { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }) return
        val radio = adapter ?: return
        addConnectedRings()
        radio.bondedDevices.forEach { addRingOption(it, it.name, false, "Pareado") }
        if (scanner == null && devices.isNotEmpty()) status = "Selecione um anel conhecido."
    }

    private fun addConnectedRings() {
        bluetooth.getConnectedDevices(BluetoothProfile.GATT).forEach {
            addRingOption(it, it.name, false, "Conectado")
        }
    }

    private fun addRingOption(device: BluetoothDevice, name: String?, hasService: Boolean, state: String?) {
        val matches = Regex("r12|colmi|smart[ _-]*ring", RegexOption.IGNORE_CASE).containsMatchIn(name.orEmpty())
        if ((!matches && !hasService) || !devices.add(device.address)) return
        val suffix = state?.let { " · $it" }.orEmpty()
        ringOptions.add(PanelAction("Usar ${name ?: "anel COLMI"}$suffix", true) {
            stopScan()
            if (snapshots.address != device.address) motionLab.reset()
            snapshots.select(device.address, name ?: "COLMI R12")
            selected = device
            showSavedReadings()
            ringOptions.clear()
            startSync()
        })
    }

    private fun connect(
        device: BluetoothDevice, request: Reading, offset: Int = 0, details: Boolean = false, setting: Int? = null
    ) {
        dayOffset = offset
        detailsRequested = details
        pendingSetting = setting
        settingReadBack = false
        sleepDetails.clear()
        sleepCharts.clear()
        reading = request
        steps.clear()
        pulseHistory.clear()
        wellnessHistory.clear()
        frames = BigDataFrames(request.command)
        historyResponse = StringBuilder()
        lastBpm = null
        lastMotion = null
        if (request == Reading.MOTION) motionLab.start()
        heartStarted = false
        heartStopping = false
        stopScan()
        status = if (autoSync) "Sincronizando ${request.title.lowercase()}…" else "Conectando ao anel…"
        link = device.connectGatt(this, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
        if (link == null) finishReading("Não foi possível conectar ao anel.")
        else {
            handler.postDelayed(readTimeout, 18000)
        }
    }

    private val readTimeout = Runnable {
        if (heartStarted) stopHeart()
        else finishReading("O anel não respondeu. Desconecte-o do QRing e tente novamente.")
    }

    private val stopTimeout = Runnable { finishReading("Medição encerrada.", measurementResult()) }
    private val completeHistory = Runnable {
        val summary = historyResponse.toString().ifEmpty { "Sem registros armazenados" }
        val detailed = if (reading == Reading.SLEEP) sleepDetails.joinToString("\n\n").ifEmpty { summary } else summary
        finishReading("Histórico atualizado.", summary)
        if (detailsRequested && visible) {
            dialog = PanelDialog.History(reading.title, detailed, emptyMap(), 1, sleepCharts.toList(),
                if (reading == Reading.OXYGEN_HISTORY) readingChart(reading.name, detailed.substringBefore("\n\n"),
                    detailed.substringBefore(" · ").takeIf { it.matches(Regex("""\d{2}/\d{2}""")) }?.let { day ->
                        val today = LocalDate.now()
                        val value = java.time.MonthDay.parse(day, DateTimeFormatter.ofPattern("dd/MM")).atYear(today.year)
                        (if (value.isAfter(today)) value.minusYears(1) else value).format(DateTimeFormatter.ofPattern("dd/MM/yyyy"))
                    }) else null)
        }
    }

    private fun measurementResult(): String = when (reading) {
        Reading.HEART -> lastBpm?.let { "$it bpm (última leitura)" }
        Reading.WORKOUT -> saveWorkout()
        Reading.OXYGEN -> lastBpm?.let { "$it%" }
        Reading.MOTION -> lastMotion
        else -> null
    } ?: "Sem amostra válida"

    private fun stopHeart() {
        val current = link ?: return
        if (!heartStarted || heartStopping) return
        heartStopping = true
        canStopMeasurement = false
        handler.removeCallbacks(readTimeout)
        handler.removeCallbacks(workoutKeepAlive)
        val packet = when (reading) {
            Reading.MOTION -> colmiPacket(0xA1, 5)
            Reading.OXYGEN -> colmiPacket(0x6A, 3)
            else -> colmiPacket(0x6A, 0)
        }
        if (writePacket(current, packet)) handler.postDelayed(stopTimeout, 1500)
        else finishReading("Medição encerrada.", measurementResult())
    }

    private fun finishReading(message: String, result: String? = null) {
        handler.removeCallbacks(readTimeout)
        handler.removeCallbacks(stopTimeout)
        handler.removeCallbacks(completeHistory)
        handler.removeCallbacks(workoutKeepAlive)
        showStopMeasurement = false
        val current = link
        link = null
        current?.close()
        status = message
        if (reading == Reading.MOTION && motionLab.active) motionLab.stop()
        val displayResult = result ?: if (reading == Reading.WORKOUT) saveWorkout() else null
        if (displayResult != null && dayOffset == 0) {
            values[reading] = displayResult
            if (reading != Reading.MOTION) snapshots.save(reading.name, displayResult)
        }
        if (autoSync) {
            archive.recordSync(snapshots.address, reading.name, result)
            if (result == null) syncFailures++ else syncSuccess++
        }
        if (autoSync && reading == Reading.BATTERY && result == null) {
            pending.forEach { archive.recordSync(snapshots.address, it.name, null, "Consulta não executada · anel sem resposta") }
            autoSync = false
            pending.clear()
        }
        if (autoSync) handler.postDelayed(runNext, 350)
    }

    private fun onLink(gatt: BluetoothGatt, action: () -> Unit) {
        handler.post { if (link === gatt) action() }
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) = onLink(gatt) {
            if (status != BluetoothGatt.GATT_SUCCESS || newState == BluetoothProfile.STATE_DISCONNECTED) {
                finishReading("Conexão com o anel encerrada ($status).")
            } else if (newState == BluetoothProfile.STATE_CONNECTED && !gatt.discoverServices()) {
                finishReading("Não foi possível descobrir os serviços do anel.")
            }
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) = onLink(gatt) {
            val notify = if (reading.big) gatt.getService(bigService)?.getCharacteristic(bigNotify)
                else gatt.getService(serviceId)?.getCharacteristic(notifyId)
            if (status != BluetoothGatt.GATT_SUCCESS || notify == null || !subscribe(gatt, notify)) {
                finishReading("Canal Bluetooth do COLMI indisponível.")
            }
        }

        override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) = onLink(gatt) {
            val notification = descriptor.characteristic.uuid
            if (reading == Reading.MOTION && notification == notifyId && status == BluetoothGatt.GATT_SUCCESS) {
                val alternate = gatt.getService(bigService)?.getCharacteristic(bigNotify)
                if (alternate != null && subscribe(gatt, alternate)) return@onLink
            }

            if (status != BluetoothGatt.GATT_SUCCESS && !(reading == Reading.MOTION && notification == bigNotify)) {
                finishReading("Canal de comandos indisponível.")
            } else {
                val packet = when (reading) {
                    Reading.STEPS -> colmiPacket(0x43, dayOffset, 0x0F, 0, 0x5F, 1)
                    Reading.HEART, Reading.WORKOUT -> colmiPacket(0x69, 1, 0)
                    Reading.HRV, Reading.STRESS -> colmiPacket(reading.command, dayOffset)
                    Reading.HR_SETTING, Reading.OXYGEN_SETTING, Reading.STRESS_SETTING -> settingsPacket()
                    Reading.OXYGEN -> colmiPacket(0x69, 3, 0x25)
                    Reading.MOTION -> colmiPacket(0xA1, 4)
                    Reading.HEART_HISTORY -> {
                        val time = LocalDate.now().minusDays(dayOffset.toLong()).atStartOfDay(ZoneId.systemDefault()).toEpochSecond()
                        colmiPacket(0x15, *IntArray(4) { index -> ((time shr (index * 8)) and 255).toInt() })
                    }
                    Reading.SLEEP, Reading.OXYGEN_HISTORY ->
                        byteArrayOf(0xBC.toByte(), reading.command.toByte(), 1, 0, 0xFF.toByte(), 0, 0xFF.toByte())
                    else -> colmiPacket(reading.command)
                }
                if (!writePacket(gatt, packet)) finishReading("Não foi possível solicitar a leitura.")
            }
        }

        override fun onCharacteristicWrite(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) =
            onLink(gatt) {
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    if (heartStarted) stopHeart()
                    else finishReading("O anel rejeitou o comando ($status).")
                } else if (pendingSetting != null && !settingReadBack) {
                    settingReadBack = true
                    if (!writePacket(gatt, colmiPacket(reading.command, 1))) {
                        finishReading("Não foi possível confirmar a configuração no anel.")
                    }
                } else if (!heartStarted && reading in setOf(Reading.HEART, Reading.OXYGEN, Reading.MOTION, Reading.WORKOUT)) {
                    heartStarted = true
                    if ((reading == Reading.HEART || reading == Reading.WORKOUT) && !writePacket(gatt, colmiPacket(0x1E, 3))) {
                        stopHeart()
                    } else {
                        this@MainActivity.status = if (reading == Reading.MOTION) "Coletando amostras do acelerômetro."
                            else "Mantenha o anel firme no dedo durante a medição."
                        canStopMeasurement = true
                        showStopMeasurement = true
                        handler.removeCallbacks(readTimeout)
                        if (reading == Reading.WORKOUT) {
                            workoutStart = SystemClock.elapsedRealtime()
                            workoutCount = 0
                            workoutSum = 0
                            workoutPeak = 0
                            stopLabel = "Encerrar treino"
                            this@MainActivity.status = "$workoutMode em andamento · mantenha o app aberto."
                            handler.postDelayed(workoutKeepAlive, 60_000)
                        } else {
                            stopLabel = "Encerrar medição"
                            handler.postDelayed(readTimeout, if (reading == Reading.MOTION) 90_000 else 45_000)
                        }
                    }
                }
            }

        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) {
            handleNotification(gatt, characteristic.uuid, value)
        }

        @Deprecated("Compatibilidade com Android 12 e anteriores")
        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            characteristic.value?.let { handleNotification(gatt, characteristic.uuid, it.copyOf()) }
        }
    }

    private fun subscribe(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic): Boolean {
        val descriptor = characteristic.getDescriptor(cccdId) ?: return false
        if (!gatt.setCharacteristicNotification(characteristic, true)) return false
        val enabled = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        return if (Build.VERSION.SDK_INT >= 33) {
            gatt.writeDescriptor(descriptor, enabled) == BluetoothStatusCodes.SUCCESS
        } else {
            descriptor.value = enabled
            gatt.writeDescriptor(descriptor)
        }
    }

    private fun writePacket(gatt: BluetoothGatt, packet: ByteArray): Boolean {
        val command = (if (reading.big) gatt.getService(bigService)?.getCharacteristic(bigWrite)
            else gatt.getService(serviceId)?.getCharacteristic(writeId)) ?: return false
        val type = if (command.properties and BluetoothGattCharacteristic.PROPERTY_WRITE != 0)
            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        else BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        return if (Build.VERSION.SDK_INT >= 33) {
            gatt.writeCharacteristic(command, packet, type) == BluetoothStatusCodes.SUCCESS
        } else {
            command.writeType = type
            command.value = packet
            gatt.writeCharacteristic(command)
        }
    }

    private fun handleNotification(gatt: BluetoothGatt, characteristic: UUID, bytes: ByteArray) {
        onLink(gatt) {
            if (reading == Reading.MOTION && (characteristic == notifyId || characteristic == bigNotify)) {
                if (!heartStopping) decodeMotion(bytes)?.let { (x, y, z) ->
                    lastMotion = "X $x  Y $y  Z $z"
                    motionLab.sample(x, y, z, SystemClock.elapsedRealtime())
                }
            } else if (reading.big && characteristic == bigNotify) {
                frames.add(bytes).forEach { appendHistory(it) }
            } else if (!reading.big && characteristic == notifyId) {
                val command = colmiResponse(bytes) ?: return@onLink
                readUart(command, bytes)
            }
        }
    }

    private fun readUart(command: Int, bytes: ByteArray) {
        if (heartStopping) {
            if (command == 0x6A) finishReading("Medição encerrada.", measurementResult())
            return
        }
        if (command != reading.command) return
        when (reading) {
            Reading.BATTERY -> if (bytes.unsigned(1) <= 100) {
                finishReading("Bateria atualizada.", batteryText(bytes))
            }
            Reading.STEPS -> if (bytes.unsigned(1) == 0xFF) {
                finishReading("Consulta concluída.", "Sem registros nesse dia")
                if (detailsRequested && visible) historyDialog("Atividade · ${historyDate()}", "Sem registros nesse dia")
            } else {
                steps.add(bytes)?.let {
                    val result = String.format(java.util.Locale("pt", "BR"),
                        "%,d passos\n%.2f km · %.1f kcal estimadas", it.steps, it.meters / 1000.0,
                        it.milliKilocalories / 1000.0)
                    val rows = steps.byTime().entries.joinToString("\n") { (slot, total) ->
                        "${clockLabel(slot * 15)} · ${total.steps} passos"
                    }
                    archive.save(snapshots.address, "STEPS", dayOffset, "$result\n\n$rows")
                    finishReading("Atividade atualizada.", result)
                    if (detailsRequested && visible) {
                        val slots = steps.byTime()
                        historyDialog("Atividade · ${historyDate()}", result + "\n\n" +
                            slots.entries.joinToString("\n") { (slot, total) -> "${clockLabel(slot * 15)} · ${total.steps} passos" },
                            slots.mapValues { it.value.steps }, 95)
                    }
                }
            }
            Reading.WORKOUT -> colmiHeartBpm(bytes)?.let {
                workoutSum += it
                workoutCount++
                workoutPeak = maxOf(workoutPeak, it)
                values[reading] = "$workoutMode · $it bpm"
            }
            Reading.HR_SETTING, Reading.OXYGEN_SETTING, Reading.STRESS_SETTING -> showSetting(bytes)
            Reading.HEART -> colmiHeartBpm(bytes)?.let {
                lastBpm = it
                values[reading] = "$it bpm"
            }
            Reading.OXYGEN -> if (bytes.unsigned(1) == 3 && bytes.unsigned(2) == 0) {
                val oxygen = bytes.unsigned(3)
                if (oxygen in 50..100) {
                    lastBpm = oxygen
                    values[reading] = "$oxygen%"
                    stopHeart()
                }
            }
            Reading.MOTION -> Unit
            Reading.HEART_HISTORY, Reading.STRESS, Reading.HRV -> {
                val parser = if (reading == Reading.HEART_HISTORY) pulseHistory else wellnessHistory
                parser.add(bytes)?.let { samples -> showSamples(samples) }
            }
            Reading.SLEEP, Reading.OXYGEN_HISTORY -> Unit
        }
    }

    private fun showSamples(samples: List<Int>) {
        val valid = when (reading) {
            Reading.HEART_HISTORY -> samples.filter { it in 25..240 }
            Reading.STRESS -> samples.filter { it in 1..100 }
            else -> samples.filter { it in 1..254 }
        }
        val unit = when (reading) {
            Reading.HEART_HISTORY -> " bpm"
            Reading.HRV -> " ms"
            else -> "/100"
        }
        if (dayOffset == 0 && reading == Reading.HEART_HISTORY && valid.isNotEmpty()) {
            snapshots.save("SYNC_HEART", "${valid.last()} bpm")
        }
        val result = if (valid.isEmpty()) "Sem registros para hoje"
        else "${valid.last()}$unit · última leitura\n${valid.min()}–${valid.max()}$unit · ${valid.size} amostras"
        finishReading("Histórico atualizado.", result.replace("para hoje", "nesse dia"))
        if (valid.isNotEmpty()) {
            val interval = if (reading == Reading.HEART_HISTORY) pulseHistory.interval else 30
            val indexed = samples.withIndex().filter { it.value in valid && it.index * interval < 1440 }
                .associate { it.index to it.value }
            val rows = indexed.entries.joinToString("\n") { (index, value) -> "${clockLabel(index * interval)} · $value$unit" }
            archive.save(snapshots.address, reading.name, dayOffset, "$result\n\n$rows")
            if (detailsRequested && visible) historyDialog("${reading.title.substringBefore(" de hoje")} · ${historyDate()}",
                if (rows.isEmpty()) "Sem registros nesse dia" else "$result\n\n$rows", indexed, 1439 / interval)
        }
    }

    private fun appendHistory(payload: ByteArray) {
        val result = if (reading == Reading.SLEEP) {
            val nights = sleepNights(payload).sortedBy { it.daysAgo }
            nights.forEach { night ->
                val date = LocalDate.now().minusDays(night.daysAgo.toLong())
                var minute = night.start
                val startedYesterday = night.start > night.end
                val names = mapOf(2 to "Leve", 3 to "Profundo", 4 to "REM", 5 to "Acordado")
                val timeline = night.segments.joinToString("\n") { (stage, length) ->
                    val time = clockLabel(minute % 1440)
                    minute += length
                    "$time · ${names[stage] ?: "Sem classificação"} · ${duration(length)}"
                }
                val startDay = (if (startedYesterday) date.minusDays(1) else date).format(DateTimeFormatter.ofPattern("dd/MM/yyyy"))
                val chart = SleepChartData(
                    "$startDay · ${clockLabel(night.start)} → ${date.format(DateTimeFormatter.ofPattern("dd/MM/yyyy"))} · ${clockLabel(night.end)}",
                    night.segments.toList()
                )
                archive.save(snapshots.address, "SLEEP", night.daysAgo, timeline, chart)
                if (detailsRequested) sleepCharts.add(chart)
                if (detailsRequested) sleepDetails.add("$startDay · ${clockLabel(night.start)} → ${dayLabel(night.daysAgo)} · ${clockLabel(night.end)}\n$timeline")
            }
            nights.firstOrNull()?.let { night ->
                snapshots.save("SYNC_SLEEP", duration(night.stages.subList(2, 5).sum()) + " · " + dayLabel(night.daysAgo))
            }
            nights.joinToString("\n\n") { night ->
                val minutes = night.stages.subList(2, 5).sum()
                "${dayLabel(night.daysAgo)} · ${duration(minutes)} de sono\n" +
                    "Leve ${duration(night.stages[2])} · Profundo ${duration(night.stages[3])}\n" +
                    "REM ${duration(night.stages[4])} · Acordado ${duration(night.stages[5])}"
            }
        } else {
            val days = oxygenDays(payload).sortedBy { it.daysAgo }
            days.firstOrNull()?.let { day ->
                snapshots.save("SYNC_OXYGEN", "${day.minimum}–${day.maximum}% · ${dayLabel(day.daysAgo)}")
            }
            days.joinToString(if (detailsRequested) "\n\n" else "\n") { day ->
                val summary = "${dayLabel(day.daysAgo)} · ${day.minimum}–${day.maximum}% · ${day.hours} h com registros"
                val details = summary + "\n" + day.hourly.entries.joinToString("\n") {
                    (hour, range) -> "${clockLabel(hour * 60)} · ${range.first}–${range.last}%"
                }
                archive.save(snapshots.address, "OXYGEN_HISTORY", day.daysAgo, details)
                if (detailsRequested) details else summary
            }
        }
        if (result.isNotEmpty()) {
            if (historyResponse.isNotEmpty()) historyResponse.append("\n\n")
            historyResponse.append(result)
        }
        handler.removeCallbacks(completeHistory)
        handler.postDelayed(completeHistory, 1600)
    }

    private fun dayLabel(daysAgo: Int): String =
        LocalDate.now().minusDays(daysAgo.toLong()).format(DateTimeFormatter.ofPattern("dd/MM"))

    private fun duration(minutes: Int): String =
        if (minutes < 60) "${minutes}min" else "${minutes / 60}h ${minutes % 60}min"

    override fun onStart() {
        super.onStart()
        visible = true
        backgroundEnabled = snapshots.backgroundEnabled
        RingSyncService.setPanelVisible(true)
        showSavedReadings()
        if (selected == null) addKnownRings()
        if (snapshots.backgroundEnabled && selected != null &&
            requiredPermissions().all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }) {
            startForegroundService(android.content.Intent(this, RingSyncService::class.java))
        }
        refreshPanel.run()
    }

    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean =
        motionLab.capture(event) || super.dispatchKeyEvent(event)

    override fun onStop() {
        motionLab.touchEnabled = false
        visible = false
        handler.removeCallbacks(refreshPanel)
        cancelSync()
        if (scanner != null) {
            stopScan()
        }
        stopHeart()
        if (motionLab.active && !heartStarted) finishReading("Leitura do acelerômetro encerrada.")
        RingSyncService.setPanelVisible(false)
        super.onStop()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, results: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, results)
        if (requestCode == 2) {
            if (results.firstOrNull() == PackageManager.PERMISSION_GRANTED) enableBackgroundSync()
            else status = "Permita notificações para sincronizar com o painel fechado."
            return
        }
        if (requestCode != 1) return
        if (results.isNotEmpty() && results.all { it == PackageManager.PERMISSION_GRANTED }) startScan()
        else status = "Autorize a busca por Bluetooth nos ajustes do Android."
    }

    override fun onDestroy() {
        stopScan()
        stopHeart()
        if (reading == Reading.WORKOUT) saveWorkout()
        handler.removeCallbacksAndMessages(null)
        link?.close()
        link = null
        super.onDestroy()
    }
}
