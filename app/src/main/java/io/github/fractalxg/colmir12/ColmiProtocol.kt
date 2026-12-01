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

private fun ByteArray.littleEndian(index: Int): Int = unsigned(index) or (unsigned(index + 1) shl 8)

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
    private val records = mutableMapOf<Int, Int>()

    fun clear() {
        day = null
        expected = 0
        records.clear()
    }

    fun add(bytes: ByteArray): Int? {
        if (bytes.unsigned(1) == 0xF0) return null
        val packetDay = Day(bytes.unsigned(1), bytes.unsigned(2), bytes.unsigned(3))
        val index = bytes.unsigned(5)
        val total = bytes.unsigned(6)
        if (index >= total) return null
        if (day == null) {
            day = packetDay
            expected = total
        }
        if (day != packetDay || total != expected) return null
        records[index] = bytes.littleEndian(9)
        return if (records.size == expected) records.values.sum() else null
    }
}
