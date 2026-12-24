package io.github.fractalxg.colmir12

internal data class QuickQuestion(val icon: Int, val text: String)

internal fun quickQuestions(topic: Topic, days: Int, onlyOneRecordDay: Boolean = false): List<QuickQuestion> = buildList {
    val single = days == 1 || onlyOneRecordDay
    val day = if (days == 1) "hoje" else "no dia registrado"
    add(QuickQuestion(R.drawable.ic_chat_trend, when {
        days == 1 -> "Como foi meu dia até agora?"
        single -> "Como foi o dia registrado?"
        else -> "O que mudou ao longo do período?"
    }))
    if (topic == Topic.ALL || topic == Topic.ROUTINE) {
        add(QuickQuestion(R.drawable.ic_chat_sleep, if (single) "Quanto tempo dormi?" else "Nos dias em que dormi mais, caminhei mais?"))
        add(QuickQuestion(R.drawable.ic_chat_steps, if (single) "Quantos passos registrei $day?" else "Em quais dias dei mais passos?"))
    }
    if (topic == Topic.ALL || topic == Topic.PULSE) {
        add(QuickQuestion(R.drawable.ic_chat_pulse, if (single) "Qual foi meu pulso médio $day?" else "Como variou o pulso médio?"))
        add(QuickQuestion(R.drawable.ic_chat_trend, if (single) "Qual foi a faixa de SpO₂ $day?" else "Como variaram as faixas de SpO₂?"))
    }
    if (topic == Topic.ALL || topic == Topic.STRESS) {
        add(QuickQuestion(R.drawable.ic_chat_pulse, if (single) "Quais foram as médias de HRV e estresse?" else "Como variaram a HRV e o estresse juntos?"))
        add(QuickQuestion(R.drawable.ic_chat_steps, if (single) "Quantas amostras de HRV foram registradas?" else "Em quais dias o estresse médio foi menor?"))
    }
    if (topic == Topic.ALL || topic == Topic.LIVE) {
        add(QuickQuestion(R.drawable.ic_chat_pulse, "Quais foram os resultados do último check-up?"))
        if (!single) add(QuickQuestion(R.drawable.ic_chat_calendar, "Como se comparam os dois últimos check-ups disponíveis?"))
    }
    add(QuickQuestion(R.drawable.ic_chat_calendar, if (single) "Quais medições ficaram incompletas $day?" else "Que lacunas limitam a comparação dos dias?"))
}
