package io.github.fractalxg.colmir12

internal enum class Reading(val title: String, val label: String, val command: Int, val big: Boolean = false) {
    BATTERY("Bateria", "Consultar bateria", 0x03),
    HEART("Frequência cardíaca", "Medir batimentos", 0x69),
    OXYGEN("Oxigênio no sangue", "Medir oxigênio", 0x69),
    STEPS("Atividade diária", "Consultar atividade", 0x43),
    HEART_HISTORY("Batimentos de hoje", "Ler histórico", 0x15),
    OXYGEN_HISTORY("Histórico de oxigênio no sangue", "Ler histórico", 0x2A, true),
    SLEEP("Sono", "Ler noites registradas", 0x27, true),
    STRESS("Estresse de hoje", "Ler histórico", 0x37),
    HRV("Variação entre batimentos de hoje", "Ler histórico", 0x39),
    HR_SETTING("Batimentos automáticos", "Consultar e ajustar", 0x16),
    OXYGEN_SETTING("Medição automática de oxigênio", "Consultar e ajustar", 0x2C),
    STRESS_SETTING("Estresse automático", "Consultar e ajustar", 0x36),
    WORKOUT("Treinos", "Iniciar treino", 0x69),
    MOTION("Acelerômetro", "Ler movimento", 0xA1)
}

internal val ringSections = listOf(
       "Medições ao vivo" to listOf(Reading.HEART, Reading.OXYGEN),
       "Atividade e descanso" to listOf(Reading.STEPS, Reading.SLEEP),
       "Histórico do anel" to listOf(Reading.HEART_HISTORY, Reading.OXYGEN_HISTORY, Reading.HRV, Reading.STRESS),
       "Treinos" to listOf(Reading.WORKOUT),
       "Coleta automática" to listOf(Reading.HR_SETTING, Reading.OXYGEN_SETTING, Reading.STRESS_SETTING),
       "Dispositivo" to listOf(Reading.BATTERY),
       "Gestos e toque" to emptyList<Reading>()
   )

internal const val INACTIVITY_SECTION = "Inatividade"

internal enum class RingArea(val label: String, vararg val sections: String) {
    HEALTH("Saúde", "Medições ao vivo", "Histórico do anel"),
    ACTIVITY("Atividade", "Atividade e descanso", "Treinos"),
    DEVICE("Anel", "Dispositivo", "Coleta automática", "Gestos e toque", INACTIVITY_SECTION)
}
