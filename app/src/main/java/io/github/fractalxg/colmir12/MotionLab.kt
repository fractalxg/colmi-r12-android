package io.github.fractalxg.colmir12

import android.os.SystemClock
import android.view.KeyEvent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import kotlin.math.sqrt

internal data class AxisPoint(val x: Float, val y: Float, val z: Float) {
    operator fun minus(other: AxisPoint) = AxisPoint(x - other.x, y - other.y, z - other.z)
    operator fun plus(other: AxisPoint) = AxisPoint(x + other.x, y + other.y, z + other.z)
    operator fun div(value: Float) = AxisPoint(x / value, y / value, z / value)
    fun dot(other: AxisPoint) = x * other.x + y * other.y + z * other.z
    fun length() = sqrt(dot(this))
}

internal data class Cadence(val intervals: Int, val elapsed: Long, val shortest: Long, val longest: Long) {
    val average: Long get() = (elapsed + intervals / 2) / intervals
    val hz: Double get() = intervals * 1000.0 / elapsed
    val minStill: Long get() = (average * 5).coerceAtLeast(100)
    val minGesture: Long get() = (average * 3).coerceAtLeast(100)
}

internal class MotionLab {
    val points = mutableStateListOf<AxisPoint>()
    var active by mutableStateOf(false)
        private set
    var cadence by mutableStateOf<Cadence?>(null)
        private set
    var baselineInput by mutableStateOf("")
    var gestureInput by mutableStateOf("")
    val canCalibrate: Boolean
        get() {
            val reading = cadence ?: return false
            val still = baselineInput.toLongOrNull() ?: return false
            val gesture = gestureInput.toLongOrNull() ?: return false
            return active && phase == Phase.IDLE && still in reading.minStill..30_000L &&
                gesture in reading.minGesture..30_000L
        }
    var message by mutableStateOf("Inicie o acelerômetro para calibrar.")
        private set
    var gestureCount by mutableIntStateOf(0)
        private set
    var touchCount by mutableIntStateOf(0)
        private set
    var lastTouch by mutableStateOf("Nenhum evento recebido.")
        private set
    var touchEnabled by mutableStateOf(false)
    private var phase = Phase.IDLE
    private var since = 0L
    private var packetStart: Long? = null
    private var lastPacket: Long? = null
    private var intervals = 0
    private var shortest = Long.MAX_VALUE
    private var longest = 0L
    private var baselineMs = 0L
    private var gestureMs = 0L
    private var gestureSamples = 0
    private var baselineCount = 0
    private val zero = AxisPoint(0f, 0f, 0f)
    private var baseline = zero
    private var peak = zero
    private var profile: AxisPoint? = null
    private var armed = true
    private var lastTrigger = 0L

    private enum class Phase { IDLE, BASELINE, GESTURE }

    fun start() {
        points.clear()
        packetStart = null
        lastPacket = null
        intervals = 0
        shortest = Long.MAX_VALUE
        longest = 0L
        cadence = null
        active = true
        message = if (profile == null) "Aguardando amostras do anel." else "Repita o gesto calibrado para testar."
    }

    fun stop() {
        active = false
        phase = Phase.IDLE
        message = if (points.isEmpty()) "Nenhuma amostra válida recebida." else "Coleta encerrada."
    }

    fun reset() {
        stop()
        profile = null
        points.clear()
        cadence = null
        gestureCount = 0
        touchCount = 0
        touchEnabled = false
        lastTouch = "Nenhum evento recebido."
    }

    fun calibrate(now: Long = SystemClock.elapsedRealtime()) {
        if (!canCalibrate) return
        baselineMs = baselineInput.toLong()
        gestureMs = gestureInput.toLong()
        gestureSamples = 0
        profile = null
        phase = Phase.BASELINE
        since = now
        baseline = zero
        baselineCount = 0
        peak = zero
        message = "1 de 2 · Mantenha o anel parado."
    }

    fun sample(x: Int, y: Int, z: Int, now: Long) {
        if (!active) return
        measureCadence(now)
        val value = AxisPoint(x.toFloat(), y.toFloat(), z.toFloat())
        if (points.size == 180) points.removeAt(0)
        points.add(value)
        when (phase) {
            Phase.BASELINE -> {
                baseline += value
                baselineCount++
                if (now - since >= baselineMs) {
                    if (baselineCount < 5) {
                        phase = Phase.IDLE
                        message = "Amostras insuficientes. Tente calibrar novamente."
                    } else {
                        baseline /= baselineCount.toFloat()
                        since = now
                        phase = Phase.GESTURE
                        message = "2 de 2 · Faça o gesto desejado uma vez e volte à posição inicial."
                    }
                }
            }
            Phase.GESTURE -> {
                gestureSamples++
                val delta = value - baseline
                if (delta.length() > peak.length()) peak = delta
                if (now - since >= gestureMs) {
                    phase = Phase.IDLE
                    profile = peak.takeIf { gestureSamples >= 3 && it.length() >= 12f }
                    armed = false
                    message = if (profile == null) "Movimento insuficiente. Tente novamente."
                        else "Gesto calibrado. Repita o movimento para testar."
                }
            }
            Phase.IDLE -> {
                val target = profile ?: return
                val delta = value - baseline
                val strength = delta.length()
                val threshold = target.length() * .55f
                if (strength < threshold * .55f) armed = true
                if (armed && now - lastTrigger >= 700 && strength >= threshold &&
                    delta.dot(target) >= .8f * strength * target.length()) {
                    armed = false
                    lastTrigger = now
                    gestureCount++
                    message = "Gesto reconhecido no app."
                }
            }
        }
    }

    private fun measureCadence(now: Long) {
        if (cadence != null) return
        val start = packetStart ?: now.also { packetStart = it }
        val previous = lastPacket
        lastPacket = now
        if (previous == null) return
        val gap = (now - previous).coerceAtLeast(0L)
        intervals++
        shortest = minOf(shortest, gap)
        longest = maxOf(longest, gap)
        val elapsed = now - start
        if (elapsed < 10_000L || intervals < 3) return
        val measured = Cadence(intervals, elapsed, shortest, longest)
        cadence = measured
        baselineInput = maxOf(1500L, measured.minStill).toString()
        gestureInput = maxOf(3500L, measured.minGesture).toString()
    }

    fun recordTouch(device: String, key: String) {
        touchCount++
        lastTouch = "$device · $key"
    }

    fun capture(event: KeyEvent): Boolean {
        val device = event.device ?: return false
        if (!touchEnabled || device.isVirtual || event.deviceId < 0) return false
        if (event.keyCode !in setOf(KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_PREVIOUS,
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE,
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT,
                KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
                KeyEvent.KEYCODE_CAMERA, KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN)) return false
        // The input device name is shown so the user can distinguish the ring from other accessories.
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            recordTouch(device.name, KeyEvent.keyCodeToString(event.keyCode).removePrefix("KEYCODE_"))
        }
        return true
    }
}

private enum class MotionPlane(val horizontal: String, val vertical: String) {
    XY("X", "Y"), XZ("X", "Z"), YZ("Y", "Z");

    fun project(point: AxisPoint): Offset = when (this) {
        XY -> Offset(point.x, point.y)
        XZ -> Offset(point.x, point.z)
        YZ -> Offset(point.y, point.z)
    }
}

@Composable
internal fun MotionLabPanel(lab: MotionLab, gestures: Boolean, start: PanelAction, stop: PanelAction?) {
    var plane by remember { mutableStateOf(MotionPlane.XY) }
    val point = lab.points.lastOrNull()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(if (gestures) "Teste local de gestos e toque" else "Acelerômetro ao vivo", style = MaterialTheme.typography.titleLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = start.run, enabled = start.enabled) { Text(start.title) }
            if (lab.active && stop != null) OutlinedButton(onClick = stop.run, enabled = stop.enabled) { Text("Encerrar") }
        }
        Text(point?.let { "X ${it.x.toInt()}  ·  Y ${it.y.toInt()}  ·  Z ${it.z.toInt()}" } ?: "Aguardando amostras XYZ",
            style = MaterialTheme.typography.titleMedium)
        val cadence = lab.cadence
        if (cadence != null) {
            Text("${cadence.intervals + 1} envios em ${cadence.elapsed} ms · %.2f envios/s".format(cadence.hz))
            Text("Intervalo médio: ${cadence.average} ms · mín. ${cadence.shortest} ms · máx. ${cadence.longest} ms")
        } else if (lab.active) {
            Text("Medindo os envios por pelo menos 10 segundos…")
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MotionPlane.entries.forEach { option ->
                FilterChip(selected = plane == option, onClick = { plane = option }, label = { Text(option.name) })
            }
        }
        Text("${plane.horizontal} na horizontal · ${plane.vertical} na vertical · unidades brutas")
        val axis = MaterialTheme.colorScheme.outline
        val color = MaterialTheme.colorScheme.primary
        Canvas(Modifier.fillMaxWidth().height(180.dp)) {
            val origin = center
            drawLine(axis, Offset(0f, origin.y), Offset(size.width, origin.y))
            drawLine(axis, Offset(origin.x, 0f), Offset(origin.x, size.height))
            val scale = lab.points.maxOfOrNull { plane.project(it).getDistance() }?.coerceAtLeast(1f) ?: 1f
            val radius = size.minDimension * .44f
            var previous: Offset? = null
            for (sample in lab.points) {
                val projected = plane.project(sample) * (radius / scale)
                val position = Offset(origin.x + projected.x, origin.y - projected.y)
                previous?.let { drawLine(color.copy(alpha = .55f), it, position, 2.dp.toPx()) }
                previous = position
            }
            previous?.let { drawCircle(color, 4.dp.toPx(), it) }
        }
        Text("Trajetória dos eixos do acelerômetro com escala automática.")
        if (gestures) {
            Text("Calibração de gesto", style = MaterialTheme.typography.titleMedium)
            Text("Mantenha a orientação do anel durante a calibração. O teste reconhece um gesto por vez e só registra a ativação nesta tela.")
            if (cadence != null) {
                OutlinedTextField(lab.baselineInput, { lab.baselineInput = it.filter(Char::isDigit).take(5) },
                    label = { Text("Tempo parado (ms)") }, singleLine = true)
                OutlinedTextField(lab.gestureInput, { lab.gestureInput = it.filter(Char::isDigit).take(5) },
                    label = { Text("Janela do gesto (ms)") }, singleLine = true)
                Text("Mínimos para esta taxa: ${cadence.minStill} ms parado e ${cadence.minGesture} ms para o gesto. Máximo de 30.000 ms por etapa.")
            } else {
                Text("A calibração fica disponível após medir a taxa de envio do anel.")
            }
            FilledTonalButton(onClick = { lab.calibrate() }, enabled = lab.canCalibrate) { Text("Calibrar gesto") }
            Text(lab.message)
            Text("Gestos reconhecidos · ${lab.gestureCount}")
            HorizontalDivider()
            Text("Teste de toque", style = MaterialTheme.typography.titleMedium)
            Text("Ative o modo de toque no anel, se disponível, e toque nele. Aqui aparecem as teclas que o Android entregar a esta tela.")
            FilledTonalButton(onClick = { lab.touchEnabled = !lab.touchEnabled }) {
                Text(if (lab.touchEnabled) "Encerrar teste de toque" else "Ouvir toque do anel")
            }
            Text("Eventos recebidos · ${lab.touchCount}")
            Text(lab.lastTouch)
        }
    }
}
