package io.github.dain98.hearth.core

import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

// Dates are yyyy-mm-dd strings in the house's timezone, as the server sends them. Weeks are counted
// from Monday 1969-12-29, so consecutive weeks are consecutive integers.
val WEEKDAYS = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")

private fun toDay(date: String) = LocalDate.parse(date).toEpochDay()
private fun fromDay(day: Long) = LocalDate.ofEpochDay(day).toString()

fun addDays(date: String, days: Int) = fromDay(toDay(date) + days)
fun daysBetween(from: String, to: String) = ChronoUnit.DAYS.between(LocalDate.parse(from), LocalDate.parse(to)).toInt()
fun weekOf(date: String) = Math.floorDiv(toDay(date) + 3, 7L).toInt()
fun weekdayOf(date: String) = Math.floorMod(toDay(date) + 3, 7L).toInt()
fun dateInWeek(week: Int, weekday: Int) = fromDay(week * 7L - 3 + weekday)

/** A day of a month, or its last day if the month is shorter. */
fun monthDay(year: Int, month: Int, day: Int): String {
    val ym = YearMonth.of(year, month)
    return ym.atDay(minOf(day, ym.lengthOfMonth())).toString()
}
