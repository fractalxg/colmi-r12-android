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
        status = TextView(this).apply { text = "Aproxime o anel para consultar a bateria."; textSize = 18f }
        root.addView(status)
        search = Button(this).apply { text = "Buscar anéis"; setOnClickListener { startScan() } }
        root.addView(search)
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
            list.addView(Button(this@MainActivity).apply {
                text = "Ler bateria · ${name ?: "Anel"}"
                setOnClickListener { if (link == null) connect(device) }
            })
        }

        override fun onScanFailed(errorCode: Int) {
            stopScan()
            search.isEnabled = true
            status.text = "Falha ao buscar anéis ($errorCode). Tente novamente."
        }
    }

    private fun connect(device: BluetoothDevice) {
        stopScan()
        search.isEnabled = false
        status.text = "Conectando ao anel…"
        link = device.connectGatt(this, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
        if (link == null) finishReading("Não foi possível conectar ao anel.")
        else handler.postDelayed(readTimeout, 15000)
    }

    private val readTimeout = Runnable { finishReading("O anel não respondeu. Desconecte-o do QRing e tente novamente.") }

    private fun finishReading(message: String) {
        handler.removeCallbacks(readTimeout)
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
            val command = gatt.getService(serviceId)?.getCharacteristic(writeId)
            if (command == null || status != BluetoothGatt.GATT_SUCCESS) {
                finishReading("Canal de comandos indisponível.")
            } else {
                val packet = ByteArray(16).apply { this[0] = 3; this[15] = 3 }
                val type = if (command.properties and BluetoothGattCharacteristic.PROPERTY_WRITE != 0)
                    BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                else BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
                val started = if (Build.VERSION.SDK_INT >= 33)
                    gatt.writeCharacteristic(command, packet, type) == BluetoothStatusCodes.SUCCESS
                else {
                    command.writeType = type
                    command.value = packet
                    gatt.writeCharacteristic(command)
                }
                if (!started) finishReading("Não foi possível solicitar a bateria.")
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

    private fun readPacket(gatt: BluetoothGatt, bytes: ByteArray) {
        if (bytes.size != 16 || bytes[0].toInt() != 3) return
        val level = bytes[1].toInt() and 255
        val checksum = (0 until 15).sumOf { bytes[it].toInt() and 255 } and 255
        if (level <= 100 && checksum == (bytes[15].toInt() and 255)) {
            onLink(gatt) { finishReading("Bateria do anel: $level%") }
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, results: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, results)
        if (requestCode != 1) return
        if (results.isNotEmpty() && results.all { it == PackageManager.PERMISSION_GRANTED }) startScan()
        else status.text = "Autorize a busca por Bluetooth nos ajustes do Android."
    }

    override fun onDestroy() {
        stopScan()
        handler.removeCallbacksAndMessages(null)
        link?.close()
        link = null
        super.onDestroy()
    }
}
