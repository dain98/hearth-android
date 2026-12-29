@file:OptIn(ExperimentalSerializationApi::class)

package io.github.dain98.hearth.core

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonClassDiscriminator

const val LAST_DAY = 31

/** Weekdays count from Monday as 0. A `day` of 31 means the last day of the month; `nth` -1 means the last one. */
@Serializable
@JsonClassDiscriminator("kind")
sealed interface Schedule {
    val every: Int

    @Serializable @SerialName("week") data class Week(override val every: Int, val days: List<Int>) : Schedule
    @Serializable @SerialName("day") data class Day(override val every: Int, val day: Int) : Schedule
    @Serializable @SerialName("nth") data class Nth(override val every: Int, val nth: Int, val weekday: Int) : Schedule
}

fun Schedule.withEvery(n: Int): Schedule = when (this) {
    is Schedule.Week -> copy(every = n)
    is Schedule.Day -> copy(every = n)
    is Schedule.Nth -> copy(every = n)
}

/** Whether the next person takes over at every occurrence or once per period (week or month). */
@Serializable enum class TurnBy { @SerialName("time") TIME, @SerialName("period") PERIOD }

data class Slot(val date: String, val index: Int)

private fun periodOf(s: Schedule, date: String) =
    if (s is Schedule.Week) weekOf(date) else date.take(4).toInt() * 12 + date.substring(5, 7).toInt() - 1

private fun datesIn(s: Schedule, period: Int): List<String> {
    if (s is Schedule.Week) return s.days.map { dateInWeek(period, it) }
    val year = Math.floorDiv(period, 12)
    val month = Math.floorMod(period, 12) + 1
    if (s is Schedule.Day) return listOf(monthDay(year, month, s.day))
    s as Schedule.Nth
    if (s.nth == -1) {
        val last = monthDay(year, month, LAST_DAY)
        return listOf(addDays(last, -((weekdayOf(last) - s.weekday + 7) % 7)))
    }
    val first = monthDay(year, month, 1)
    return listOf(addDays(first, (s.weekday - weekdayOf(first) + 7) % 7 + (s.nth - 1) * 7))
}

/** Due dates on or after `start`, without end. `index` says whose turn it is. */
fun slots(s: Schedule, turnBy: TurnBy, start: String): Sequence<Slot> = sequence {
    val base = periodOf(s, start)
    val skipped = if (turnBy == TurnBy.TIME) datesIn(s, base).count { it < start } else 0
    var k = 0
    while (true) {
        val dates = datesIn(s, base + k * s.every)
        dates.forEachIndexed { i, date -> if (date >= start) yield(Slot(date, if (turnBy == TurnBy.TIME) k * dates.size + i - skipped else k)) }
        k++
    }
}

/** Where a schedule starts counting. If nothing is left in this week or month, that's the next one. */
fun startFrom(s: Schedule, wanted: String): String {
    val period = periodOf(s, wanted)
    if (datesIn(s, period).any { it >= wanted }) return wanted
    return if (s is Schedule.Week) dateInWeek(period + 1, 0) else monthDay((period + 1) / 12, (period + 1) % 12 + 1, 1)
}

private fun ordinal(n: Int) = "$n" + if (n % 100 in 11..13) "th" else when (n % 10) { 1 -> "st"; 2 -> "nd"; 3 -> "rd"; else -> "th" }
val NTH = listOf(1 to "first", 2 to "second", 3 to "third", 4 to "fourth", -1 to "last")
fun dayName(day: Int) = if (day == LAST_DAY) "last day" else ordinal(day)

/** "a, b, and c", the way the web app joins names. */
fun listOfNames(items: List<String>) = when (items.size) {
    0 -> ""
    1 -> items[0]
    2 -> "${items[0]} and ${items[1]}"
    else -> items.dropLast(1).joinToString(", ") + ", and " + items.last()
}

fun describe(s: Schedule): String {
    if (s is Schedule.Week) {
        val names = listOfNames(s.days.map { WEEKDAYS[it] })
        return when {
            s.every > 2 -> "Every ${s.every} weeks on $names"
            s.every == 2 -> if (s.days.size == 1) "Every other $names" else "Every other week on $names"
            s.days.size == 7 -> "Every day"
            s.days == listOf(0, 1, 2, 3, 4) -> "Monday to Friday"
            else -> "Every $names"
        }
    }
    val on = if (s is Schedule.Nth) "${NTH.first { it.first == s.nth }.second} ${WEEKDAYS[s.weekday]}" else dayName((s as Schedule.Day).day)
    return if (s.every > 1) "Every ${s.every} months on the $on" else "${on.replaceFirstChar(Char::uppercase)} of each month"
}
