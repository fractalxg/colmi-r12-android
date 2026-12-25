package io.github.fractalxg.colmir12

import java.time.LocalDate
import org.junit.Test

class HistoryDigestTest {
    private val today = LocalDate.of(2026, 1, 2)
    private fun record(key: String, body: String) = PanelDialog.History("private", body, emptyMap(), 1,
        chart = readingChart(key, body))

    @Test fun limitsDaysAndMetricsAndOmitsMissingDates() {
        val digest = analyzeHistory(3, Topic.LIVE, today) { metric, date ->
            check(metric == "CHECKUP")
            if (date == "2026-01-01") null else record(metric, checkupSummary(70, null))
        }
        check(digest.daily.lines().map { it.take(10) } == listOf("2025-12-31", "2026-01-02"))
        check("SpO₂" !in digest.daily && "70 bpm" in digest.daily)
        check(analyzeHistory(7, Topic.ALL, today) { _, _ -> null }.daily.isEmpty())
    }

    @Test fun aggregatesSamplesWithoutRawRowsOrIdentifiers() {
        val digest = analyzeHistory(1, Topic.PULSE, today) { metric, _ ->
            if (metric == "HEART_HISTORY") record(metric, "08:00 · 60 bpm\n08:05 · 80 bpm")
            else record(metric, "07:00 · 95–97%\n08:00 · 96–99%")
        }
        check("70 bpm" in digest.daily && "95–99%" in digest.daily && "n=2" in digest.daily)
        val request = geminiRequest("Como variou?", digest.daily).toString()
        check("private" !in request && "08:00" !in request && "Como variou?" in request)
        check(runCatching { geminiRequest("Teste", "") }.isFailure)
    }

    @Test fun pairsActivityWithNextWakeDateAndOmitsTodayFromWeekdayGroups() {
        val result = analyzeHistory(7, Topic.ROUTINE, today) { metric, day ->
            val i = LocalDate.parse(day).toEpochDay() - today.toEpochDay() + 6
            if (i < 0) null else if (metric == "STEPS") record(metric, "${100 + i * i} passos")
            else record(metric, "").copy(sleep = listOf(SleepChartData("", listOf(2 to (300 + (i - 1) * (i - 1)).toInt()))))
        }
        check("Passos × sono registrado no dia seguinte · r = 1 · 6 pares" in result.statistics)
        check("(4 dias) · sáb–dom" in result.statistics)
    }

    @Test fun excludesAwakeTimeAndKeepsStepTotal() {
        val sleep = SleepChartData("", listOf(2 to 120, 3 to 60, 4 to 30, 5 to 20))
        check(dailyReading("SLEEP", record("SLEEP", "").copy(sleep = listOf(sleep)))?.text == "sono 210 min")
        check(dailyReading("STEPS", record("STEPS", "6.240 passos\n08:00 · 500 passos"))?.text == "6.240 passos")
    }
}
