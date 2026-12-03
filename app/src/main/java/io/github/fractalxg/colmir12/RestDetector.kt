package io.github.fractalxg.colmir12

internal class RestDetector {
    private data class Sample(val time: Long, val x: Int, val y: Int, val z: Int)

    private val samples = ArrayDeque<Sample>()
    private val windowMs = 10_000L
    private val maxGapMs = 3_000L
    private val tolerance = 8 // Unidades brutas em cada eixo.

    fun clear() = samples.clear()

    fun add(time: Long, x: Int, y: Int, z: Int) {
        val previous = samples.lastOrNull()
        if (previous != null && time - previous.time > maxGapMs) clear()
        samples.addLast(Sample(time, x, y, z))
        while (samples.size > 1 && time - samples[1].time >= windowMs) samples.removeFirst()
    }

    fun status(finishedAt: Long? = null): String {
        val first = samples.firstOrNull()
        val last = samples.lastOrNull()
        if (first == null || last == null || (finishedAt != null && finishedAt - last.time > maxGapMs)) {
            return if (finishedAt == null) "Aguardando amostras do acelerômetro…" else "Estado desconhecido · sem amostras recentes"
        }
        val moving = samples.maxOf { it.x } - samples.minOf { it.x } > tolerance ||
            samples.maxOf { it.y } - samples.minOf { it.y } > tolerance ||
            samples.maxOf { it.z } - samples.minOf { it.z } > tolerance
        if (moving) return if (finishedAt == null) "Movimento detectado" else "Último teste · movimento detectado"
        if (samples.size < 5 || last.time - first.time < windowMs) {
            return if (finishedAt == null) "Verificando se o anel ficou imóvel…" else "Estado desconhecido · amostras insuficientes"
        }
        return if (finishedAt == null) "Anel imóvel há pelo menos 10 s" else "Último teste · anel imóvel por pelo menos 10 s"
    }
}
