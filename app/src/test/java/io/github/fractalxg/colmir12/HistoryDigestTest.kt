package io.github.fractalxg.colmir12

import java.time.LocalDate
import org.junit.Test

class HistoryDigestTest {
    private val today = LocalDate.of(2026, 1, 2)
    private fun record(key: String, body: String) = PanelDialog.History("private", body, emptyMap(), 1,
        chart = readingChart(key, body))

    @Test fun limitsDaysAndMetricsAndOmitsMissingDates() {
        val digest = historyDigest(3, Topic.LIVE, today) { metric, date ->
            check(metric == "CHECKUP")
            if (date == "2026-01-01") null else record(metric, checkupSummary(70, null))
        }
        check(digest.lines().map { it.take(10) } == listOf("2025-12-31", "2026-01-02"))
        check("SpO₂" !in digest && "70 bpm" in digest)
        check(historyDigest(7, Topic.ALL, today) { _, _ -> null }.isEmpty())
    }

    @Test fun aggregatesSamplesWithoutRawRowsOrIdentifiers() {
        val digest = historyDigest(1, Topic.PULSE, today) { metric, _ ->
            if (metric == "HEART_HISTORY") record(metric, "08:00 · 60 bpm\n08:05 · 80 bpm")
            else record(metric, "07:00 · 95–97%\n08:00 · 96–99%")
        }
        check("70 bpm" in digest && "95–99%" in digest && "n=2" in digest)
        val request = geminiRequest("Como variou?", digest).toString()
        check("private" !in request && "08:00" !in request && "Como variou?" in request)
        check(runCatching { geminiRequest("Teste", "") }.isFailure)
    }

    @Test fun excludesAwakeTimeAndKeepsStepTotal() {
        val sleep = SleepChartData("", listOf(2 to 120, 3 to 60, 4 to 30, 5 to 20))
        check(dailyValue("SLEEP", record("SLEEP", "").copy(sleep = listOf(sleep))) == "sono 210 min")
        check(dailyValue("STEPS", record("STEPS", "6.240 passos\n08:00 · 500 passos")) == "6.240 passos")
    }
}
