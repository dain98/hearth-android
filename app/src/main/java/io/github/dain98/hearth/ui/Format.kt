package io.github.dain98.hearth.ui

import android.text.format.DateFormat
import io.github.dain98.hearth.core.House
import io.github.dain98.hearth.core.Share
import io.github.dain98.hearth.core.currencyDigits
import io.github.dain98.hearth.core.daysBetween
import io.github.dain98.hearth.core.moneyInput
import io.github.dain98.hearth.core.parseMoney
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Currency
import java.util.Locale
import kotlin.math.roundToInt

private fun format(skeleton: String, date: String): String {
    val locale = Locale.getDefault()
    return LocalDate.parse(date).format(DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, skeleton), locale))
}
fun dayMonth(date: String) = format("dMMM", date)
fun dayOnly(date: String) = format("d", date)
fun weekday(date: String) = format("EEEE", date)
fun weekdayDate(date: String) = format("EEEdMMM", date)
fun fullDate(date: String) = format("dMMMyyyy", date)
fun monthYear(date: String) = format("MMMMyyyy", date)

fun money(amount: Long, currency: String): String = NumberFormat.getCurrencyInstance().apply {
    // A currency this phone has never heard of keeps the phone's own symbol off the amount.
    try { this.currency = Currency.getInstance(currency) } catch (_: IllegalArgumentException) { return "$currency ${moneyInput(amount, currency)}" }
    minimumFractionDigits = currencyDigits(currency)
    maximumFractionDigits = currencyDigits(currency)
}.format(amount.toBigDecimal().movePointLeft(currencyDigits(currency)))

fun House.cash(amount: Long) = money(amount, currency)

/** Something to fix before a form can be sent. */
class Problem(message: String) : Exception(message)

fun need(text: String, what: String) = text.trim().ifEmpty { throw Problem("$what is empty.") }

/** Reads an amount someone typed, or says what to fix. */
fun readMoney(text: String, currency: String) = parseMoney(text, currency)
    ?: throw Problem("Enter the amount like ${money(1250, currency).filter { it.isDigit() || it in ".," }}, without symbols or spaces.")

/** "today", "tomorrow", "in 9 days", "in 3 weeks", "in 4 months". */
fun howSoon(today: String, date: String): String {
    fun count(n: Int, unit: String) = "in $n $unit${if (n == 1) "" else "s"}"
    val days = daysBetween(today, date)
    return when {
        days == 0 -> "today"
        days == 1 -> "tomorrow"
        days < 14 -> count(days, "day")
        days < 60 -> count((days / 7.0).roundToInt(), "week")
        else -> count((days / 30.4).roundToInt(), "month")
    }
}

fun List<Share>.of(memberId: Int) = firstOrNull { it.memberId == memberId }?.amount
