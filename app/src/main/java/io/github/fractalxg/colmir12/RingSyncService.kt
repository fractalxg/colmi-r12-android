package io.github.fractalxg.colmir12

import android.Manifest
import android.annotation.SuppressLint
import android.app.*
import android.bluetooth.*
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.*
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

@SuppressLint("MissingPermission")
class RingSyncService : Service() {
    companion object {
        private const val INTERVAL = 300_000L
        internal const val STOP = "io.github.fractalxg.colmir12.STOP_SYNC"
        private var panelVisible = false
        private var active: RingSyncService? = null

        internal fun setPanelVisible(visible: Boolean) {
            panelVisible = visible
            val service = active ?: return
            if (visible) service.closeConnection()
            else if (service.nextDue <= SystemClock.elapsedRealtime()) {
                service.handler.removeCallbacks(service.tick)
                service.handler.postDelayed(service.tick, 1800)
            }
        }

        internal fun wake() {
            active?.tick?.run()
        }
    }

    private enum class Metric(val key: String, val opcode: Int, val big: Boolean = false) {
        BATTERY("BATTERY", 0x03), STEPS("STEPS", 0x43), HEART("HEART_HISTORY", 0x15),
        SLEEP("SLEEP", 0x27, true), OXYGEN("OXYGEN_HISTORY", 0x2A, true),
        STRESS("STRESS", 0x37), HRV("HRV", 0x39)
    }

    private val handler = Handler(Looper.getMainLooper())
    private val archive by lazy { RingArchive(this) }
    private val snapshots by lazy { RingSnapshots(this) }
    private val bluetooth by lazy { getSystemService(BluetoothManager::class.java) }
    private val alarm by lazy { getSystemService(AlarmManager::class.java) }
    private val alarmIntent by lazy {
        PendingIntent.getBroadcast(this, 77, Intent(this, RingSyncAlarm::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }
    private val uartService = UUID.fromString("6e40fff0-b5a3-f393-e0a9-e50e24dcca9e")
    private val uartWrite = UUID.fromString("6e400002-b5a3-f393-e0a9-e50e24dcca9e")
    private val uartNotify = UUID.fromString("6e400003-b5a3-f393-e0a9-e50e24dcca9e")
    private val bigService = UUID.fromString("de5bf728-d711-4e47-af26-65e3012a5dc7")
    private val bigWrite = UUID.fromString("de5bf72a-d711-4e47-af26-65e3012a5dc7")
    private val bigNotify = UUID.fromString("de5bf729-d711-4e47-af26-65e3012a5dc7")
    private val cccd = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    private var link: BluetoothGatt? = null
    private var lock: PowerManager.WakeLock? = null
    private var nextDue = 0L
    private val pending = ArrayDeque<Metric>()
    private var metric: Metric? = null
    private var syncRing: String? = null
    private var bigAvailable = false
    private var writeInFlight = false
    private val steps = StepRecords()
    private var samples = SampleHistory(3, 48)
    private var frames = BigDataFrames(0)
    private val nights = linkedMapOf<Int, SleepNight>()
    private val oxygen = linkedMapOf<Int, OxygenDay>()
    private val timeout = Runnable {
        if (metric == null || writeInFlight) failConnection() else {
            metric?.let { archive.recordSync(syncRing, it.key, null) }
            metric = null
            nextMetric()
        }
    }
    private val settle = Runnable { finishBigHistory() }
    private val tick = Runnable { poll() }

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) snapshots.backgroundEnabled = false
        if (!snapshots.backgroundEnabled || snapshots.address == null || !hasPermission()) {
            stopSelf()
            return START_NOT_STICKY
        }
        startForeground(41, ringSyncNotification(this))
        active = this
        if (nextDue == 0L && !panelVisible) poll()
        return START_STICKY
    }

    private fun hasPermission(): Boolean = Build.VERSION.SDK_INT < 31 ||
        checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    private fun poll() {
        handler.removeCallbacks(tick)
        if (!snapshots.backgroundEnabled || !hasPermission()) {
            stopSelf()
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (nextDue > now) {
            schedule(nextDue - now)
            return
        }
        if (panelVisible) {
            // The panel owns the BLE connection until it is closed.
            alarm.cancel(alarmIntent)
            return
        }
        nextDue = now + INTERVAL
        schedule(INTERVAL)
        val address = snapshots.address ?: return
        val adapter = bluetooth.adapter ?: return
        if (!adapter.isEnabled || !BluetoothAdapter.checkBluetoothAddress(address)) return
        closeConnection()
        syncRing = address
        pending.addAll(Metric.entries)
        bigAvailable = false
        lock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ColmiR12:sync").apply { acquire(100_000) }
        link = adapter.getRemoteDevice(address).connectGatt(this, false, callback, BluetoothDevice.TRANSPORT_LE)
        if (link == null) failConnection() else handler.postDelayed(timeout, 15_000)
    }

    private fun schedule(delay: Long) {
        handler.postDelayed(tick, delay)
        alarm.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, nextDue, alarmIntent)
    }

    private fun failConnection() {
        val current = metric ?: pending.removeFirstOrNull()
        current?.let { archive.recordSync(syncRing, it.key, null) }
        pending.forEach { archive.recordSync(syncRing, it.key, null, "Consulta não executada · conexão indisponível") }
        closeConnection()
    }

    private fun closeConnection() {
        handler.removeCallbacks(timeout)
        handler.removeCallbacks(settle)
        val previous = link
        link = null
        metric = null
        writeInFlight = false
        pending.clear()
        syncRing = null
        previous?.close()
        lock?.let { if (it.isHeld) it.release() }
        lock = null
    }

    override fun onDestroy() {
        if (active === this) active = null
        handler.removeCallbacksAndMessages(null)
        alarm.cancel(alarmIntent)
        closeConnection()
        super.onDestroy()
    }

    private fun onLink(gatt: BluetoothGatt, action: () -> Unit) {
        handler.post { if (link === gatt && !panelVisible) action() }
    }

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, state: Int) = onLink(gatt) {
            if (status != BluetoothGatt.GATT_SUCCESS || state == BluetoothProfile.STATE_DISCONNECTED) {
                failConnection()
            } else if (state == BluetoothProfile.STATE_CONNECTED && !gatt.discoverServices()) {
                failConnection()
            }
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) = onLink(gatt) {
            val notify = gatt.getService(uartService)?.getCharacteristic(uartNotify)
            if (status != BluetoothGatt.GATT_SUCCESS || notify == null || !subscribe(gatt, notify)) failConnection()
        }

        override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) = onLink(gatt) {
            if (descriptor.characteristic.uuid == uartNotify) {
                if (status != BluetoothGatt.GATT_SUCCESS) failConnection()
                else {
                    val alternate = gatt.getService(bigService)?.getCharacteristic(bigNotify)
                    if (alternate == null || !subscribe(gatt, alternate)) nextMetric()
                }
            } else {
                bigAvailable = status == BluetoothGatt.GATT_SUCCESS
                nextMetric()
            }
        }

        override fun onCharacteristicWrite(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) = onLink(gatt) {
            writeInFlight = false
            if (status != BluetoothGatt.GATT_SUCCESS) {
                metric?.let { archive.recordSync(syncRing, it.key, null, "Falha ao enviar consulta") }
                metric = null
            }
            if (metric == null) nextMetric()
        }

        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) {
            onLink(gatt) { read(characteristic.uuid, value) }
        }

        @Deprecated("Compatibilidade com Android 12 e anteriores")
        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            val value = characteristic.value?.copyOf() ?: return
            onLink(gatt) { read(characteristic.uuid, value) }
        }
    }

    private fun subscribe(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic): Boolean {
        val descriptor = characteristic.getDescriptor(cccd) ?: return false
        if (!gatt.setCharacteristicNotification(characteristic, true)) return false
        val enable = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        return if (Build.VERSION.SDK_INT >= 33)
            gatt.writeDescriptor(descriptor, enable) == BluetoothStatusCodes.SUCCESS
        else {
            descriptor.value = enable
            gatt.writeDescriptor(descriptor)
        }
    }

    private fun nextMetric() {
        handler.removeCallbacks(timeout)
        handler.removeCallbacks(settle)
        val gatt = link ?: return
        while (pending.isNotEmpty()) {
            val request = pending.removeFirst()

            val characteristic = if (request.big) gatt.getService(bigService)?.getCharacteristic(bigWrite)
                else gatt.getService(uartService)?.getCharacteristic(uartWrite)
            if (characteristic == null || (request.big && !bigAvailable)) {
                archive.recordSync(syncRing, request.key, null, "Canal de leitura indisponível")
                continue
            }
            metric = request
            steps.clear()
            samples = if (request == Metric.HEART) SampleHistory(6, 288) else SampleHistory(3, 48)
            frames = BigDataFrames(request.opcode)
            nights.clear()
            oxygen.clear()
            if (write(gatt, characteristic, packet(request))) {
                writeInFlight = true
                handler.postDelayed(timeout, 10_000)
                return
            }
            archive.recordSync(syncRing, request.key, null, "Falha ao enviar consulta")
            metric = null
        }
        closeConnection()
    }

    private fun packet(request: Metric): ByteArray = when (request) {
        Metric.STEPS -> colmiPacket(0x43, 0, 0x0F, 0, 0x5F, 1)
        Metric.HEART -> {
            val midnight = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toEpochSecond()
            colmiPacket(0x15, *IntArray(4) { index -> ((midnight shr (index * 8)) and 255).toInt() })
        }
        Metric.SLEEP, Metric.OXYGEN ->
            byteArrayOf(0xBC.toByte(), request.opcode.toByte(), 1, 0, 0xFF.toByte(), 0, 0xFF.toByte())
        else -> colmiPacket(request.opcode)
    }

    private fun write(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, bytes: ByteArray): Boolean {
        val type = if (characteristic.properties and BluetoothGattCharacteristic.PROPERTY_WRITE != 0)
            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT else BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        return if (Build.VERSION.SDK_INT >= 33)
            gatt.writeCharacteristic(characteristic, bytes, type) == BluetoothStatusCodes.SUCCESS
        else {
            characteristic.writeType = type
            characteristic.value = bytes
            gatt.writeCharacteristic(characteristic)
        }
    }

    private fun read(channel: UUID, bytes: ByteArray) {
        val request = metric ?: return
        if (request.big) {
            if (channel != bigNotify) return
            val complete = frames.add(bytes)
            if (complete.isEmpty()) return
            complete.forEach { payload ->
                if (request == Metric.SLEEP) sleepNights(payload).forEach { nights[it.daysAgo] = it }
                else oxygenDays(payload).forEach { oxygen[it.daysAgo] = it }
            }
            handler.removeCallbacks(settle)
            handler.postDelayed(settle, 1600)
            return
        }
        if (channel != uartNotify || colmiResponse(bytes) != request.opcode) return
        val result = when (request) {
            Metric.BATTERY -> bytes.unsigned(1).takeIf { it <= 100 }?.let { batteryText(bytes) }
            Metric.STEPS -> if (bytes.unsigned(1) == 0xFF) "Sem registros para hoje" else steps.add(bytes)?.let {
                String.format(Locale("pt", "BR"), "%,d passos\n%.2f km · %.1f kcal estimadas",
                    it.steps, it.meters / 1000.0, it.milliKilocalories / 1000.0)
            }
            Metric.HEART, Metric.STRESS, Metric.HRV -> samples.add(bytes)?.let { summarize(request, it) }
            else -> null
        }
        if (result != null) finish(result)
    }

    private fun summarize(request: Metric, values: List<Int>): String {
        val (range, unit) = when (request) {
            Metric.HEART -> (25..240) to " bpm"
            Metric.STRESS -> (1..100) to "/100"
            else -> (1..254) to " ms"
        }
        val valid = values.filter { it in range }
        if (valid.isEmpty()) return "Sem registros para hoje"
        if (request == Metric.HEART) snapshots.save("SYNC_HEART", "${valid.last()} bpm")
        val result = "${valid.last()}$unit · última leitura\n${valid.min()}–${valid.max()}$unit · ${valid.size} amostras"
        val interval = if (request == Metric.HEART) samples.interval else 30
        val details = values.withIndex().filter { it.value in range && it.index * interval < 1440 }
            .joinToString("\n") { "${archiveClock(it.index * interval)} · ${it.value}$unit" }
        archive.save(snapshots.address, request.key, 0, "$result\n\n$details")
        return result
    }

    private fun finishBigHistory() {
        val result = if (metric == Metric.SLEEP) {
            val list = nights.values.sortedBy { it.daysAgo }
            list.forEach { night ->
                val date = LocalDate.now().minusDays(night.daysAgo.toLong())
                val start = if (night.start > night.end) date.minusDays(1) else date
                val chart = SleepChartData("$start · ${archiveClock(night.start)} → $date · ${archiveClock(night.end)}", night.segments)
                val stages = night.stages
                archive.save(snapshots.address, "SLEEP", night.daysAgo,
                    "Leve ${duration(stages[2])} · Profundo ${duration(stages[3])}\nREM ${duration(stages[4])} · Acordado ${duration(stages[5])}", chart)
            }
            list.firstOrNull()?.let {
                snapshots.save("SYNC_SLEEP", "${duration(it.stages.subList(2, 5).sum())} · ${day(it.daysAgo)}")
            }
            list.joinToString("\n\n") {
                val (light, deep, rem, awake) = it.stages.subList(2, 6)
                "${day(it.daysAgo)} · ${duration(light + deep + rem)} de sono\n" +
                    "Leve ${duration(light)} · Profundo ${duration(deep)}\nREM ${duration(rem)} · Acordado ${duration(awake)}"
            }
        } else {
            val list = oxygen.values.sortedBy { it.daysAgo }
            list.forEach { day ->
                val details = day.hourly.entries.joinToString("\n") { (hour, range) ->
                    "${archiveClock(hour * 60)} · ${range.first}–${range.last}%"
                }
                archive.save(snapshots.address, "OXYGEN_HISTORY", day.daysAgo, details)
            }
            list.firstOrNull()?.let { snapshots.save("SYNC_OXYGEN", "${it.minimum}–${it.maximum}% · ${day(it.daysAgo)}") }
            list.joinToString("\n") { "${day(it.daysAgo)} · ${it.minimum}–${it.maximum}% · ${it.hours} h com registros" }
        }
        finish(result.ifEmpty { "Sem registros armazenados" })
    }

    private fun archiveClock(minutes: Int): String =
        String.format(Locale.ROOT, "%02d:%02d", minutes / 60, minutes % 60)

    private fun day(offset: Int): String =
        LocalDate.now().minusDays(offset.toLong()).format(DateTimeFormatter.ofPattern("dd/MM"))

    private fun duration(minutes: Int): String =
        if (minutes < 60) "${minutes}min" else "${minutes / 60}h ${minutes % 60}min"

    private fun finish(result: String) {
        val current = metric ?: return
        archive.recordSync(syncRing, current.key, result)
        if (current == Metric.STEPS) {
            val rows = steps.byTime().entries.joinToString("\n") { (slot, total) ->
                "${archiveClock(slot * 15)} · ${total.steps} passos"
            }
            if (!result.startsWith("Sem registros")) archive.save(snapshots.address, current.key, 0, "$result\n\n$rows")
        }
        snapshots.save(current.key, result)
        metric = null
        if (!writeInFlight) nextMetric()
    }
}

class RingSyncAlarm : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = RingSyncService.wake()
}

internal fun ringSyncNotification(context: Context): Notification {
    val channel = "ring_sync"
    context.getSystemService(NotificationManager::class.java).createNotificationChannel(
        NotificationChannel(channel, "Sincronização do anel", NotificationManager.IMPORTANCE_LOW))
    val open = PendingIntent.getActivity(context, 41, Intent(context, MainActivity::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    val stop = PendingIntent.getService(context, 41, Intent(context, RingSyncService::class.java).setAction(RingSyncService.STOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    return Notification.Builder(context, channel)
        .setSmallIcon(android.R.drawable.stat_notify_sync)
        .setContentTitle("Sincronização do COLMI R12")
        .setContentText("Tentativas de leitura a cada 5 minutos")
        .setContentIntent(open).setOngoing(true)
        .addAction(Notification.Action.Builder(null, "Parar", stop).build())
        .build()
}
