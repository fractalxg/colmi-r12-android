package io.github.fractalxg.colmir12

import org.junit.Test

class QuickQuestionsTest {
    @Test fun eachSelectionHasDistinctDirectQuestions() {
        for (topic in Topic.entries) for (days in listOf(1, 7, 14, 30)) {
            val prompts = quickQuestions(topic, days).map { it.text }
            check(prompts.size >= 3 && prompts.distinct() == prompts)
            check(prompts.all { it.endsWith("?") && it.length <= 600 })
        }
    }

    @Test fun avoidsComparisonsWithOnlyOneDay() {
        val prompts = quickQuestions(Topic.ALL, 30, onlyOneRecordDay = true)
        check(prompts.none { "hoje" in it.text || "dois últimos" in it.text || Regex("""\bdias\b""").containsMatchIn(it.text) })
        check(quickQuestions(Topic.LIVE, 7).any { "dois últimos" in it.text })
    }

    @Test fun suggestionsRespectSelectedGroup() {
        check(quickQuestions(Topic.STRESS, 7).none { "passos" in it.text || "SpO₂" in it.text })
        check(quickQuestions(Topic.ROUTINE, 7).any { "dormi" in it.text })
        check(quickQuestions(Topic.PULSE, 1).any { "SpO₂" in it.text })
    }
}
