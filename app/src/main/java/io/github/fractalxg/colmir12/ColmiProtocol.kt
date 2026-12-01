package io.github.fractalxg.colmir12

internal fun ByteArray.unsigned(index: Int): Int = this[index].toInt() and 0xFF

private fun ByteArray.checksum(): Int = (0 until 15).sumOf { unsigned(it) } and 0xFF

internal fun colmiPacket(vararg fields: Int): ByteArray = ByteArray(16).apply {
    fields.forEachIndexed { index, value -> this[index] = value.toByte() }
    this[15] = checksum().toByte()
}

internal fun colmiResponse(bytes: ByteArray): Int? {
    if (bytes.size != 16 || bytes.checksum() != bytes.unsigned(15)) return null
    return bytes.unsigned(0) and 0x7F
}

internal fun ByteArray.littleEndian(index: Int): Int = unsigned(index) or (unsigned(index + 1) shl 8)

internal fun colmiHeartBpm(bytes: ByteArray): Int? {
    if (bytes.unsigned(1) != 1 || bytes.unsigned(2) != 0) return null
    val intervalMs = bytes.littleEndian(6)
    val bpm = if (intervalMs in 250..2400) (60_000 + intervalMs / 2) / intervalMs else bytes.unsigned(3)
    return bpm.takeIf { it in 25..240 }
}

internal class StepRecords {
    private data class Day(val year: Int, val month: Int, val day: Int)

    private var day: Day? = null
    private var expected = 0
    private val records = mutableMapOf<Int, ActivityTotals>()
    private var newCalories = false
    private val slots = sortedMapOf<Int, ActivityTotals>()

    fun clear() {
        day = null
        expected = 0
        records.clear()
        newCalories = false
        slots.clear()
    }

    fun byTime(): Map<Int, ActivityTotals> = slots.toMap()

    fun add(bytes: ByteArray): ActivityTotals? {
        if (bytes.unsigned(1) == 0xF0) {
            newCalories = bytes.unsigned(3) == 1
            return null
        }
        val packetDay = Day(bytes.unsigned(1), bytes.unsigned(2), bytes.unsigned(3))
        val index = bytes.unsigned(5)
        val total = bytes.unsigned(6)
        if (index >= total) return null
        if (day == null) {
            day = packetDay
            expected = total
        }
        if (day != packetDay || total != expected) return null
        records[index] = ActivityTotals(
            bytes.littleEndian(9), bytes.littleEndian(11),
            bytes.littleEndian(7) * if (newCalories) 10 else 1
        )
        val time = bytes.unsigned(4)
        if (time in 0..95) records[index]?.let { slots[time] = it }
        if (records.size != expected) return null
        return ActivityTotals(
            records.values.sumOf { it.steps }, records.values.sumOf { it.meters },
            records.values.sumOf { it.milliKilocalories }
        )
    }
}

internal data class ActivityTotals(val steps: Int, val meters: Int, val milliKilocalories: Int)

internal class SampleHistory(private val firstOffset: Int, private val maxSlots: Int) {
    private var expected = 0
    var interval = 5
        private set
    private val packets = sortedMapOf<Int, ByteArray>()

    fun clear() {
        expected = 0
        packets.clear()
        interval = 5
    }

    fun add(packet: ByteArray): List<Int>? {
        val index = packet.unsigned(1)
        if (index == 0xFF) return emptyList()
        if (index == 0) {
            // The stress and HRV logs have four data packets after their header.
            if (maxSlots == 288) interval = packet.unsigned(3).takeIf { it in 1..60 } ?: 5
            expected = if (maxSlots == 48) 5 else packet.unsigned(2).coerceAtMost(64)
            return if (expected <= 1) emptyList() else null
        }
        if (index !in 1 until expected) return null
        packets[index] = packet
        if (packets.size != expected - 1) return null
        return packets.flatMap { (part, bytes) ->
            (if (part == 1) firstOffset else 2).until(15).map { bytes.unsigned(it) }
        }.take(maxSlots)
    }
}

internal class BigDataFrames(private val type: Int) {
    private var pending = byteArrayOf()

    fun add(chunk: ByteArray): List<ByteArray> {
        if (chunk.isEmpty()) return emptyList()
        pending += chunk
        val frames = mutableListOf<ByteArray>()
        while (pending.size >= 6) {
            if (pending.unsigned(0) != 0xBC) {
                pending = byteArrayOf()
                break
            }
            val length = pending.littleEndian(2)
            if (length > 8192) {
                pending = byteArrayOf()
                break
            }
            if (pending.size < 6 + length) break
            if (pending.unsigned(1) == type) frames.add(pending.copyOfRange(6, 6 + length))
            pending = pending.copyOfRange(6 + length, pending.size)
        }
        return frames
    }
}

internal data class SleepNight(val daysAgo: Int, val stages: List<Int>, val start: Int, val end: Int, val segments: List<Pair<Int, Int>>)

internal fun sleepNights(payload: ByteArray): List<SleepNight> {
    if (payload.isEmpty()) return emptyList()
    val nights = mutableListOf<SleepNight>()
    var index = 1
    repeat(payload.unsigned(0)) {
        if (index + 2 > payload.size) return emptyList()
        val daysAgo = payload.unsigned(index)
        val length = payload.unsigned(index + 1)
        index += 2
        if (length < 4 || length % 2 != 0 || index + length > payload.size) return emptyList()
        val start = payload.littleEndian(index)
        val end = payload.littleEndian(index + 2)
        val stages = MutableList(6) { 0 }
        val segments = mutableListOf<Pair<Int, Int>>()
        for (offset in index + 4 until index + length step 2) {
            val stage = payload.unsigned(offset)
            val duration = payload.unsigned(offset + 1)
            if (stage in 2..5) stages[stage] += duration
            if (duration != 0) segments.add(stage to duration)
        }
        if (stages.sum() > 0) nights.add(SleepNight(daysAgo, stages, start, end, segments))
        index += length
    }
    return nights
}

internal data class OxygenDay(val daysAgo: Int, val minimum: Int, val maximum: Int, val hours: Int, val hourly: Map<Int, IntRange>)

internal fun oxygenDays(payload: ByteArray): List<OxygenDay> {
    val days = mutableListOf<OxygenDay>()
    for (offset in 0..(payload.size - 49) step 49) {
        val ranges = (offset + 1 until offset + 49 step 2).mapIndexedNotNull { hour, index ->
            val min = payload.unsigned(index)
            val max = payload.unsigned(index + 1)
            if (min in 1..100 && max in min..100) hour to (min..max) else null
        }
        if (ranges.isNotEmpty()) {
            days.add(OxygenDay(payload.unsigned(offset), ranges.minOf { it.second.first }, ranges.maxOf { it.second.last }, ranges.size, ranges.toMap()))
        }
    }
    return days
}

internal data class MotionSample(val x: Int, val y: Int, val z: Int)

internal fun decodeMotion(bytes: ByteArray): MotionSample? {
    // Motion notifications use the literal 0xA1 opcode, including its high bit.
    if (bytes.size < 8 || bytes.unsigned(0) != 0xA1 || bytes.unsigned(1) != 0x03) return null
    fun axis(offset: Int): Int =
        ((bytes.unsigned(offset) shl 8) or bytes.unsigned(offset + 1)).toShort().toInt()
    return MotionSample(axis(2), axis(4), axis(6))
}

internal fun batteryText(packet: ByteArray): String {
    val percent = "${packet.unsigned(1)}%"
    return when (packet.unsigned(2)) {
        0 -> "$percent · Fora da carga"
        1 -> "$percent · Carregando"
        else -> percent
    }
}
