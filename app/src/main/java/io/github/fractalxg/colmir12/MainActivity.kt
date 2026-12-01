package io.github.fractalxg.colmir12

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.bluetooth.*
import android.bluetooth.le.*
import android.content.pm.PackageManager
import android.os.*
import android.widget.*
import java.util.UUID
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.content.res.ColorStateList
import android.os.SystemClock
import android.view.View

@SuppressLint("MissingPermission")
class MainActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private val bluetooth by lazy { getSystemService(BluetoothManager::class.java) }
    private val adapter by lazy { bluetooth.adapter }
    private val serviceId = UUID.fromString("6e40fff0-b5a3-f393-e0a9-e50e24dcca9e")
    private val writeId = UUID.fromString("6e400002-b5a3-f393-e0a9-e50e24dcca9e")
    private val notifyId = UUID.fromString("6e400003-b5a3-f393-e0a9-e50e24dcca9e")
    private val cccdId = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    private var scanner: BluetoothLeScanner? = null
    private var link: BluetoothGatt? = null
    private val bigService = UUID.fromString("de5bf728-d711-4e47-af26-65e3012a5dc7")
    private val bigWrite = UUID.fromString("de5bf72a-d711-4e47-af26-65e3012a5dc7")
    private val bigNotify = UUID.fromString("de5bf729-d711-4e47-af26-65e3012a5dc7")

    private enum class Reading(val title: String, val label: String, val command: Int, val big: Boolean = false) {
        BATTERY("Bateria", "Consultar bateria", 0x03),
        HEART("Frequência cardíaca", "Medir batimentos", 0x69),
        OXYGEN("Oxigenação", "Medir SpO₂", 0x69),
        STEPS("Atividade diária", "Consultar atividade", 0x43),
        HEART_HISTORY("Batimentos de hoje", "Ler histórico", 0x15),
        OXYGEN_HISTORY("Histórico de SpO₂", "Ler histórico", 0x2A, true),
        SLEEP("Sono", "Ler noites registradas", 0x27, true),
        STRESS("Estresse de hoje", "Ler histórico", 0x37),
        HRV("HRV de hoje", "Ler histórico", 0x39),
        MOTION("Acelerômetro", "Ler movimento", 0xA1)
    }
    private var reading = Reading.BATTERY
    private val steps = StepRecords()
    private val pulseHistory = SampleHistory(6, 288)
    private val wellnessHistory = SampleHistory(3, 48)
    private var frames = BigDataFrames(0)
    private val values = mutableMapOf<Reading, TextView>()
    private val actions = mutableListOf<Button>()
    private var selected: BluetoothDevice? = null
    private lateinit var sync: Button
    private lateinit var backgroundSync: Button
    private val snapshots by lazy { RingSnapshots(this) }
    private val pending = ArrayDeque<Reading>()
    private var autoSync = false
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
    private var historyResponse = StringBuilder()
    private val pageBackground = 0xFF0D1719.toInt()
    private val surface = 0xFF172628.toInt()
    private val textForeground = 0xFFF0FAF7.toInt()
    private val muted = 0xFFA6BFBB.toInt()
    private val accent = 0xFF91F1CE.toInt()
    private var lastBpm: Int? = null
    private var heartStarted = false
    private var heartStopping = false
    private lateinit var stopHeartButton: Button
    private val devices = mutableSetOf<String>()
    private lateinit var search: Button
    private lateinit var status: TextView
    private lateinit var list: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = pageBackground
        window.navigationBarColor = pageBackground
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(20), dp(22), dp(24))
        }
        val scroll = ScrollView(this).apply {
            setBackgroundColor(pageBackground)
            clipToPadding = false
            addView(root)
        }
        scroll.setOnApplyWindowInsetsListener { view, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(android.view.WindowInsets.Type.systemBars())
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            }
            insets
        }

        root.addView(label("COLMI R12", 34, textForeground, true))
        status = label("Aproxime o anel para começar.", 16, muted).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        root.addView(status)
        search = button("Buscar anéis", true) { startScan() }
        root.addView(search)
        sync = button("Sincronizar agora") {
            if (autoSync) cancelSync() else startSync()
        }
        root.addView(sync)
        backgroundSync = button("Ativar sincronização em segundo plano") { toggleBackgroundSync() }
        root.addView(backgroundSync)
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(list)
        stopHeartButton = button("Encerrar medição") { stopHeart() }.apply { visibility = View.GONE }
        root.addView(stopHeartButton)

        val groups = listOf(
            "Medições ao vivo" to listOf(Reading.HEART, Reading.OXYGEN),
            "Atividade e descanso" to listOf(Reading.STEPS, Reading.SLEEP),
            "Histórico do anel" to listOf(Reading.HEART_HISTORY, Reading.OXYGEN_HISTORY, Reading.HRV, Reading.STRESS),
            "Dispositivo" to listOf(Reading.BATTERY, Reading.MOTION)
        )
        for ((title, metrics) in groups) {
            root.addView(label(title, 20, accent, true).apply { setPadding(0, dp(22), 0, dp(10)) })
            metrics.forEach { root.addView(metricCard(it)) }
        }
        setContentView(scroll)
        restoreRing()
        showSavedReadings()
        updateActions()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

    private fun label(value: String, size: Int, color: Int, bold: Boolean = false) =
        TextView(this).apply {
            text = value
            textSize = size.toFloat()
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun button(title: String, primary: Boolean = false, action: () -> Unit) = Button(this).apply {
        text = title
        isAllCaps = false
        textSize = 15f
        minHeight = dp(48)
        background = rounded(if (primary) accent else 0xFF29443F.toInt(), 14)
        val color = if (primary) Color.rgb(13, 33, 28) else textForeground
        setTextColor(ColorStateList(arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()), intArrayOf(0xFF8FA9A3.toInt(), color)))
        setPadding(dp(14), dp(8), dp(14), dp(8))
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) }
        setOnClickListener { action() }
    }

    private fun metricCard(metric: Reading) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(surface, 18)
        setPadding(dp(16), dp(14), dp(16), dp(14))
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }
        addView(label(metric.title, 15, muted, true))
        val value = label("Sem leitura", 20, textForeground, true).apply { setPadding(0, dp(5), 0, 0) }
        values[metric] = value
        addView(value)
        val action = button(metric.label) { selected?.let { if (link == null) connect(it, metric) } }
        action.contentDescription = "${metric.title}. ${metric.label}"
        actions.add(action)
        addView(action)
    }

    private fun updateActions() {
        val ready = selected != null && link == null && scanner == null && !autoSync
        actions.forEach { it.isEnabled = ready }
        sync.isEnabled = ready || autoSync
        sync.text = if (autoSync) "Parar sincronização" else "Sincronizar agora"
        search.isEnabled = link == null && scanner == null && !autoSync
        backgroundSync.isEnabled = selected != null || snapshots.backgroundEnabled
        backgroundSync.text = if (snapshots.backgroundEnabled) "Desativar sincronização em segundo plano"
            else "Sincronizar em segundo plano"
    }

    private fun toggleBackgroundSync() {
        if (snapshots.backgroundEnabled) {
            snapshots.backgroundEnabled = false
            stopService(android.content.Intent(this, RingSyncService::class.java))
            updateActions()
        } else if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 2)
        } else enableBackgroundSync()
    }

    private fun enableBackgroundSync() {
        if (selected == null) return
        if (requiredPermissions().any { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }) {
            status.text = "Autorize o Bluetooth em Buscar anéis."
            return
        }
        snapshots.backgroundEnabled = true
        startForegroundService(android.content.Intent(this, RingSyncService::class.java))
        updateActions()
    }

    private fun restoreRing() {
        val address = snapshots.address ?: return
        if (!BluetoothAdapter.checkBluetoothAddress(address)) return
        selected = adapter?.getRemoteDevice(address)
        if (selected != null) status.text = "${snapshots.ringName} selecionado."
    }

    private fun showSavedReadings() {
        for ((metric, view) in values) {
            val saved = snapshots.read(metric.name)
            view.text = if (saved == null) "Sem leitura"
            else if (metric == Reading.STEPS && !saved.isToday()) "${saved.text}\nConsulta de ${saved.dateLabel()}"
            else saved.text
        }
    }

    private fun startSync() {
        if (!visible || selected == null || link != null || scanner != null || autoSync) return
        if (requiredPermissions().any { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }) {
            status.text = "Autorize o Bluetooth em Buscar anéis para sincronizar."
            return
        }
        if (adapter?.isEnabled != true) {
            status.text = "Ative o Bluetooth para sincronizar."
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
            status.text = if (syncFailures == 0) "Sincronização concluída." else "$syncSuccess consultas recebidas · $syncFailures sem resposta."
            updateActions()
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

    private fun startScan() {
        val permissions = requiredPermissions()
        if (permissions.any { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }) {
            requestPermissions(permissions, 1)
            return
        }
        val activeScanner = adapter?.bluetoothLeScanner
        if (activeScanner == null) {
            status.text = "Ative o Bluetooth e tente novamente."
            return
        }
        devices.clear()
        list.removeAllViews()
        status.text = "Buscando anéis próximos…"
        addKnownRings()
        search.isEnabled = false
        scanner = activeScanner
        updateActions()
        activeScanner.startScan(scanCallback)
        handler.postDelayed(scanTimeout, 8000)
    }

    private val scanTimeout = Runnable {
        stopScan()
        status.text = if (devices.isEmpty()) "Nenhum anel encontrado." else "Selecione seu anel."
        updateActions()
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
            updateActions()
            status.text = "Falha ao buscar anéis ($errorCode). Tente novamente."
        }
    }

    private fun addKnownRings() {
        if (requiredPermissions().any { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }) return
        val radio = adapter ?: return
        val connected = bluetooth.getConnectedDevices(BluetoothProfile.GATT)
        connected.forEach { addRingOption(it, it.name, false, "Conectado") }
        radio.bondedDevices.forEach { addRingOption(it, it.name, false, "Pareado") }
        if (scanner == null && devices.isNotEmpty()) status.text = "Selecione um anel conhecido."
    }

    private fun addRingOption(device: BluetoothDevice, name: String?, hasService: Boolean, state: String?) {
        val matches = Regex("r12|colmi|smart[ _-]*ring", RegexOption.IGNORE_CASE).containsMatchIn(name.orEmpty())
        if ((!matches && !hasService) || !devices.add(device.address)) return
        val suffix = state?.let { " · $it" }.orEmpty()
        list.addView(button("Usar ${name ?: "anel COLMI"}$suffix") {
            stopScan()
            snapshots.select(device.address, name ?: "COLMI R12")
            selected = device
            showSavedReadings()
            list.removeAllViews()
            updateActions()
            startSync()
        })
    }

    private fun connect(device: BluetoothDevice, request: Reading) {
        reading = request
        steps.clear()
        pulseHistory.clear()
        wellnessHistory.clear()
        frames = BigDataFrames(request.command)
        historyResponse = StringBuilder()
        lastBpm = null
        lastMotion = null
        heartStarted = false
        heartStopping = false
        stopScan()
        search.isEnabled = false
        status.text = if (autoSync) "Sincronizando ${request.title.lowercase()}…" else "Conectando ao anel…"
        link = device.connectGatt(this, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
        if (link == null) finishReading("Não foi possível conectar ao anel.")
        else {
            updateActions()
            handler.postDelayed(readTimeout, 18000)
        }
    }

    private val readTimeout = Runnable {
        if (heartStarted) stopHeart()
        else finishReading("O anel não respondeu. Desconecte-o do QRing e tente novamente.")
    }

    private val stopTimeout = Runnable { finishReading("Medição encerrada.", measurementResult()) }
    private val completeHistory = Runnable { finishReading("Histórico atualizado.", historyResponse.toString().ifEmpty { "Sem registros armazenados" }) }

    private fun measurementResult(): String = when (reading) {
        Reading.HEART -> lastBpm?.let { "$it bpm (última leitura)" }
        Reading.OXYGEN -> lastBpm?.let { "$it%" }
        Reading.MOTION -> lastMotion
        else -> null
    } ?: "Sem amostra válida"

    private fun stopHeart() {
        val current = link ?: return
        if (!heartStarted || heartStopping) return
        heartStopping = true
        stopHeartButton.isEnabled = false
        handler.removeCallbacks(readTimeout)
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
        stopHeartButton.visibility = View.GONE
        val current = link
        link = null
        current?.close()
        status.text = message
        if (result != null) {
            values[reading]?.text = result
            if (reading != Reading.MOTION) snapshots.save(reading.name, result)
        }
        if (autoSync) {
            if (result == null) syncFailures++ else syncSuccess++
        }
        if (autoSync && reading == Reading.BATTERY && result == null) {
            autoSync = false
            pending.clear()
        }
        updateActions()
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
                    Reading.STEPS -> colmiPacket(0x43, 0, 0x0F, 0, 0x5F, 1)
                    Reading.HEART -> colmiPacket(0x69, 1, 0)
                    Reading.OXYGEN -> colmiPacket(0x69, 3, 0x25)
                    Reading.MOTION -> colmiPacket(0xA1, 4)
                    Reading.HEART_HISTORY -> {
                        val time = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toEpochSecond()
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
                } else if (!heartStarted && reading in setOf(Reading.HEART, Reading.OXYGEN, Reading.MOTION)) {
                    heartStarted = true
                    if (reading == Reading.HEART && !writePacket(gatt, colmiPacket(0x1E, 3))) {
                        stopHeart()
                    } else {
                        this@MainActivity.status.text = if (reading == Reading.MOTION) "Mova a mão para atualizar os eixos."
                            else "Mantenha o anel firme no dedo durante a medição."
                        stopHeartButton.isEnabled = true
                        stopHeartButton.visibility = View.VISIBLE
                        handler.removeCallbacks(readTimeout)
                        handler.postDelayed(readTimeout, if (reading == Reading.MOTION) 20000 else 45000)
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
                    values[reading]?.text = lastMotion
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
                finishReading("Bateria atualizada.", "${bytes.unsigned(1)}%")
            }
            Reading.STEPS -> if (bytes.unsigned(1) == 0xFF) {
                finishReading("Consulta concluída.", "Sem registros para hoje")
            } else {
                steps.add(bytes)?.let {
                    val result = String.format(java.util.Locale("pt", "BR"),
                        "%,d passos\n%.2f km · %.1f kcal estimadas", it.steps, it.meters / 1000.0,
                        it.milliKilocalories / 1000.0)
                    finishReading("Atividade atualizada.", result)
                }
            }
            Reading.HEART -> colmiHeartBpm(bytes)?.let {
                lastBpm = it
                values[reading]?.text = "$it bpm"
            }
            Reading.OXYGEN -> if (bytes.unsigned(1) == 3 && bytes.unsigned(2) == 0) {
                val oxygen = bytes.unsigned(3)
                if (oxygen in 50..100) {
                    lastBpm = oxygen
                    values[reading]?.text = "$oxygen%"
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
        if (reading == Reading.HEART_HISTORY && valid.isNotEmpty()) {
            snapshots.save("SYNC_HEART", "${valid.last()} bpm")
        }
        val result = if (valid.isEmpty()) "Sem registros para hoje"
        else "${valid.last()}$unit · última leitura\n${valid.min()}–${valid.max()}$unit · ${valid.size} amostras"
        finishReading("Histórico atualizado.", result)
    }

    private fun appendHistory(payload: ByteArray) {
        val result = if (reading == Reading.SLEEP) {
            val nights = sleepNights(payload).sortedBy { it.daysAgo }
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
            days.joinToString("\n") { day ->
                "${dayLabel(day.daysAgo)} · ${day.minimum}–${day.maximum}% · ${day.hours} h com registros"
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
        RingSyncService.setPanelVisible(true)
        showSavedReadings()
        if (selected == null) addKnownRings()
        if (snapshots.backgroundEnabled && selected != null &&
            requiredPermissions().all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }) {
            startForegroundService(android.content.Intent(this, RingSyncService::class.java))
        }
        refreshPanel.run()
    }

    override fun onStop() {
        visible = false
        handler.removeCallbacks(refreshPanel)
        cancelSync()
        if (scanner != null) {
            stopScan()
            updateActions()
        }
        stopHeart()
        RingSyncService.setPanelVisible(false)
        super.onStop()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, results: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, results)
        if (requestCode == 2) {
            if (results.firstOrNull() == PackageManager.PERMISSION_GRANTED) enableBackgroundSync()
            else status.text = "Permita notificações para sincronizar com o painel fechado."
            return
        }
        if (requestCode != 1) return
        if (results.isNotEmpty() && results.all { it == PackageManager.PERMISSION_GRANTED }) startScan()
        else status.text = "Autorize a busca por Bluetooth nos ajustes do Android."
    }

    override fun onDestroy() {
        stopScan()
        stopHeart()
        handler.removeCallbacksAndMessages(null)
        link?.close()
        link = null
        super.onDestroy()
    }
}
