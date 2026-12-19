package io.github.fractalxg.colmir12
import org.junit.Test

class RingPanelTest {
    @Test fun eachSectionHasOneArea() {
        val groups = RingArea.entries.flatMap { it.sections.toList() }
        check(RingArea.entries.size == 3 && groups.sorted() == (ringSections.map { it.first } + INACTIVITY_SECTION).sorted())
    }

    @Test fun peakUsesOnlyMatchingSamples() {
        val steps = readingChart("STEPS", "08:00 · 15 passos\n08:15 · 180 passos", "01/01/2026")
        val pulse = readingChart("HEART_HISTORY", "08:10 · 55 bpm\n08:15 · 80 bpm\n08:25 · 100 bpm\n08:30 · 150 bpm", "01/01/2026")!!
        val text = peakActivity(steps, pulse)!!
        check("90 bpm" in text && "180 passos" in text && "2 medições" in text)
        check(peakActivity(steps, pulse.copy(caption = "02/01/2026")) == null)
        check(peakActivity(steps, pulse.copy(samples = pulse.samples.take(1))) == null)
        check(peakActivity(steps, null) == null)
        check(peakActivity(readingChart("STEPS", "500 passos", pulse.caption), pulse) == null)
    }
}
