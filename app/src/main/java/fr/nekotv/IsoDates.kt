package fr.nekotv

import java.time.LocalDate

/**
 * Jour d'une date « aaaa-mm-jj » (TMDb, Cinemeta), ou null. Sans exception pour une date vide ou
 * mal formée : LocalDate.parse en levait une par fiche sans date, jusque dans les tris des rangées
 * « Au cinéma », recalculés sur le fil de l'interface.
 */
internal fun isoDay(value: String?): LocalDate? {
    if (value == null || value.length != 10 || value[4] != '-' || value[7] != '-') return null
    for (i in value.indices) if (i != 4 && i != 7 && value[i] !in '0'..'9') return null
    val year = value.substring(0, 4).toInt()
    val month = value.substring(5, 7).toInt()
    val day = value.substring(8, 10).toInt()
    if (month !in 1..12 || day !in 1..31) return null
    return if (day <= java.time.YearMonth.of(year, month).lengthOfMonth()) LocalDate.of(year, month, day) else null
}
