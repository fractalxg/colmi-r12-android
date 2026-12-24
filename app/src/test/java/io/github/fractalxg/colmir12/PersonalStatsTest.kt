package io.github.fractalxg.colmir12

import java.time.LocalDate
import org.junit.Test
import kotlin.math.abs

class PersonalStatsTest {
    private val today = LocalDate.of(2026, 1, 3)
    private fun series(vararg values: Double) = values.mapIndexed { i, v -> today.plusDays(i.toLong()) to v }.toMap()

    @Test fun referenceRequiresSevenDaysAndResistsOutliers() {
        check(personalMedian(List(6) { 72.0 }) == null)
        check(personalMedian(List(6) { 72.0 } + 190.0) == 72.0)
        check(personalMedian((1..8).map { it.toDouble() }) == 4.5)
    }

    @Test fun slopeUsesCalendarTimeAndSkipsGaps() {
        val values = mapOf(today to 10.0, today.plusDays(2) to 14.0, today.plusDays(6) to 22.0)
        check(abs(dailySlope(values)!! - 2.0) < 1e-8)
        check(dailySlope(series(1.0, 2.0)) == null)
    }

    @Test fun correlationsUseOnlySharedDatesAndNonconstantData() {
        val x = series(1.0, 2.0, 3.0, 4.0, 5.0, 99.0)
        val y = series(5.0, 4.0, 3.0, 2.0, 1.0)
        check(pearson(x, y) == (-1.0 to 5))
        check(pearson(x, y - today) == null)
        check(pearson(x, y.mapValues { 1.0 }) == null)
    }

    @Test fun comparesAdjacentPeriodsAndExcludesCurrentDaysFromBaseline() {
        val result = analyzeHistory(7, Topic.LIVE, today) { key, date ->
            check(key == "CHECKUP")
            val age = today.toEpochDay() - LocalDate.parse(date).toEpochDay()
            val pulse = when (age) {
                in 0L..6L -> 90
                in 7L..13L -> 70
                in 14L..36L -> 60
                else -> error("outside selection")
            }
            PanelDialog.History("", checkupSummary(pulse, null), emptyMap(), 1)
        }
        check(result.count == 7 && "Média atual 90" in result.statistics)
        check("Anterior 70 · 7/7 dias · diferença 20" in result.statistics)
        check("Referência 60 · 30/30 dias · diferença 30" in result.statistics)
        check(result.preview(false) == result.daily && "70 bpm" !in result.daily)
        check("SpO₂" !in result.statistics)
    }

    @Test fun keepsOnlyFourSuccessfulPairsAndOneCopyOfCurrentData() {
        val exchanges = (1..6).map { Exchange("q$it", "a$it") } +
            listOf(Exchange("failed", "error", true), Exchange("pending", null))
        val turns = geminiRequest("E ontem?", "dados privados", exchanges).getJSONArray("contents")
        check(turns.length() == 9)
        check("q3" in turns.getJSONObject(0).toString())
        for (i in 0..8) {
            check(turns.getJSONObject(i).getString("role") == if (i % 2 == 0) "user" else "model")
            check(("dados privados" in turns.getJSONObject(i).toString()) == (i == 8))
        }
        check("failed" !in turns.toString() && "pending" !in turns.toString())
        check(geminiRequest("Nova", "dados").getJSONArray("contents").length() == 1)
    }
}
