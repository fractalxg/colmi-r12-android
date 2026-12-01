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

@SuppressLint("MissingPermission")
class MainActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private val adapter by lazy { getSystemService(BluetoothManager::class.java).adapter }
    private val serviceId = UUID.fromString("6e40fff0-b5a3-f393-e0a9-e50e24dcca9e")
    private val writeId = UUID.fromString("6e400002-b5a3-f393-e0a9-e50e24dcca9e")
    private val notifyId = UUID.fromString("6e400003-b5a3-f393-e0a9-e50e24dcca9e")
    private val cccdId = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    private var scanner: BluetoothLeScanner? = null
    private var link: BluetoothGatt? = null
    private enum class Reading(val label: String) {
        BATTERY("Ler bateria"), STEPS("Consultar passos"), HEART("Medir batimentos")
    }
    private var reading = Reading.BATTERY
    private val steps = StepRecords()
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
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val padding = (24 * resources.displayMetrics.density).toInt()
            setPadding(padding, padding, padding, padding)
        }
        root.setOnApplyWindowInsetsListener { view, insets ->
            val margin = (24 * resources.displayMetrics.density).toInt()
            if (Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(android.view.WindowInsets.Type.systemBars())
                view.setPadding(margin + bars.left, margin + bars.top, margin + bars.right, margin + bars.bottom)
            }
            insets
        }
        root.addView(TextView(this).apply { text = "COLMI R12"; textSize = 30f })
        status = TextView(this).apply { text = "Aproxime o anel para consultar suas leituras."; textSize = 18f }
        root.addView(status)
        search = Button(this).apply { text = "Buscar anéis"; setOnClickListener { startScan() } }
        root.addView(search)
        stopHeartButton = Button(this).apply {
            text = "Encerrar medição"
            visibility = android.view.View.GONE
            setOnClickListener { stopHeart() }
        }
        root.addView(stopHeartButton)
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(list)
        setContentView(ScrollView(this).apply { addView(root) })
    }

    private fun startScan() {
        val permissions = if (Build.VERSION.SDK_INT >= 31)
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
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
        search.isEnabled = false
        scanner = activeScanner
        activeScanner.startScan(scanCallback)
        handler.postDelayed(scanTimeout, 8000)
    }

    private val scanTimeout = Runnable {
        stopScan()
        status.text = if (devices.isEmpty()) "Nenhum anel encontrado." else "Selecione seu anel."
        search.isEnabled = true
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
            val matches = Regex("r12|colmi|smart[ _-]*ring", RegexOption.IGNORE_CASE)
                .containsMatchIn(name.orEmpty())
            val hasService = result.scanRecord?.serviceUuids?.any { it.uuid == serviceId } == true
            if ((!matches && !hasService) || !devices.add(device.address)) return
            list.addView(TextView(this@MainActivity).apply { text = name ?: "Anel COLMI" })
            Reading.entries.forEach { request ->
                list.addView(Button(this@MainActivity).apply {
                    text = request.label
                    setOnClickListener { if (link == null) connect(device, request) }
                })
            }
        }

        override fun onScanFailed(errorCode: Int) {
            stopScan()
            search.isEnabled = true
            status.text = "Falha ao buscar anéis ($errorCode). Tente novamente."
        }
    }

    private fun connect(device: BluetoothDevice, request: Reading) {
        reading = request
        steps.clear()
        lastBpm = null
        heartStarted = false
        heartStopping = false
        stopScan()
        search.isEnabled = false
        status.text = "Conectando ao anel…"
        link = device.connectGatt(this, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
        if (link == null) finishReading("Não foi possível conectar ao anel.")
        else handler.postDelayed(readTimeout, 15000)
    }

    private val readTimeout = Runnable {
        if (heartStarted) stopHeart()
        else finishReading("O anel não respondeu. Desconecte-o do QRing e tente novamente.")
    }

    private val stopTimeout = Runnable { finishReading(heartResult()) }

    private fun heartResult(): String = lastBpm?.let { "Última leitura: $it bpm" }
        ?: "Nenhuma leitura de frequência cardíaca recebida."

    private fun stopHeart() {
        val current = link ?: return
        if (!heartStarted || heartStopping) return
        heartStopping = true
        stopHeartButton.isEnabled = false
        handler.removeCallbacks(readTimeout)
        if (writePacket(current, colmiPacket(0x6A, 0))) {
            handler.postDelayed(stopTimeout, 1500)
        } else finishReading(heartResult())
    }

    private fun finishReading(message: String) {
        handler.removeCallbacks(readTimeout)
        handler.removeCallbacks(stopTimeout)
        stopHeartButton.visibility = android.view.View.GONE
        val current = link
        link = null
        current?.close()
        status.text = message
        search.isEnabled = true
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
            val notify = gatt.getService(serviceId)?.getCharacteristic(notifyId)
            val descriptor = notify?.getDescriptor(cccdId)
            if (status != BluetoothGatt.GATT_SUCCESS || notify == null || descriptor == null ||
                !gatt.setCharacteristicNotification(notify, true)) {
                finishReading("Canal Bluetooth do COLMI indisponível.")
            } else {
                val enabled = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                val started = if (Build.VERSION.SDK_INT >= 33)
                    gatt.writeDescriptor(descriptor, enabled) == BluetoothStatusCodes.SUCCESS
                else {
                    descriptor.value = enabled
                    gatt.writeDescriptor(descriptor)
                }
                if (!started) finishReading("Não foi possível ativar as respostas do anel.")
            }
        }

        override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) = onLink(gatt) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                finishReading("Canal de comandos indisponível.")
            } else {
                val packet = when (reading) {
                    Reading.BATTERY -> colmiPacket(0x03)
                    Reading.STEPS -> colmiPacket(0x43, 0, 0x0F, 0, 0x5F, 1)
                    Reading.HEART -> colmiPacket(0x69, 1, 0)
                }
                if (!writePacket(gatt, packet)) finishReading("Não foi possível solicitar a leitura.")
            }
        }

        override fun onCharacteristicWrite(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) =
            onLink(gatt) {
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    if (heartStarted) stopHeart()
                    else finishReading("O anel rejeitou o comando ($status).")
                } else if (reading == Reading.HEART && !heartStarted) {
                    heartStarted = true
                    if (!writePacket(gatt, colmiPacket(0x1E, 3))) {
                        stopHeart()
                    } else {
                        this@MainActivity.status.text = "Mantenha o anel no dedo. Buscando batimentos…"
                        stopHeartButton.isEnabled = true
                        stopHeartButton.visibility = android.view.View.VISIBLE
                        handler.removeCallbacks(readTimeout)
                        handler.postDelayed(readTimeout, 45000)
                    }
                }
            }

        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) {
            if (characteristic.uuid == notifyId) readPacket(gatt, value)
        }

        @Deprecated("Compatibilidade com Android 12 e anteriores")
        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            if (characteristic.uuid == notifyId) characteristic.value?.let { readPacket(gatt, it) }
        }
    }

    private fun writePacket(gatt: BluetoothGatt, packet: ByteArray): Boolean {
        val command = gatt.getService(serviceId)?.getCharacteristic(writeId) ?: return false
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

    private fun readPacket(gatt: BluetoothGatt, bytes: ByteArray) {
        val command = colmiResponse(bytes) ?: return
        onLink(gatt) {
            when (reading) {
                Reading.BATTERY -> if (command == 0x03 && bytes.unsigned(1) <= 100) {
                    finishReading("Bateria do anel: ${bytes.unsigned(1)}%")
                }
                Reading.STEPS -> if (command == 0x43) {
                    if (bytes.unsigned(1) == 0xFF) {
                        finishReading("Sem registros de passos para hoje.")
                    } else {
                        steps.add(bytes)?.let { finishReading("Passos de hoje: $it") }
                    }
                }
                Reading.HEART -> if (heartStopping && command == 0x6A) {
                    finishReading(heartResult())
                } else if (heartStarted && !heartStopping && command == 0x69) {
                    colmiHeartBpm(bytes)?.let {
                        lastBpm = it
                        status.text = "Frequência cardíaca ao vivo: $it bpm"
                    }
                }
            }
        }
    }

    override fun onStop() {
        stopHeart()
        super.onStop()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, results: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, results)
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
