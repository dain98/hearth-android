package io.github.dain98.hearth.core

import kotlinx.serialization.Serializable
import java.time.LocalDate

@Serializable data class ReceiptFacts(val shop: String? = null, val amount: Long? = null, val date: String? = null)

private val I = RegexOption.IGNORE_CASE
private val SPLIT_POINT = Regex("""(\d)\s*([.,])\s*(?=\d)""")
private val WHOLE = Regex("""(?<![\d.,:/-])(?:\d{1,3}(?:[.,]\d{3})+|\d{3,8})(?![\d:/-])""")
private val DECIMALS = Regex("""(?<![\d.,])(?:\d{1,3}(?:[.,]\d{3})+|\d{1,7})[.,]\d{2}(?![\d%.,])""")
private val BEST_TOTAL = Regex("""grand\s*total|(?:amount|balance|total)\s*(?:due|paid)|to\s*pay|합\s*계|총\s*액|결\s*제\s*금\s*액|받\s*을\s*금\s*액""", I)
private val TOTAL = Regex("""\bt[o0]ta[l1i]\b""", I)
private val NOT_TOTAL = Regex("""sub\s*-?\s*t[o0]ta|saving|discount|^[^\p{L}\d_]*(?:sales\s*)?(?:tax|vat)|t[o0]ta[l1i]\s*(?:tax|vat|items?|savings?|discount)|\bchange\b|\btender|\bcash\b|points|소\s*계|부\s*가\s*세|할\s*인|거\s*스\s*름""", I)

private fun amountsIn(line: String, digits: Int): List<Long> {
    // Scans often put a space beside the decimal point.
    val tidy = line.replace(SPLIT_POINT, "$1$2")
    return (if (digits == 0) WHOLE else DECIMALS).findAll(tidy).mapNotNull { it.value.filter(Char::isDigit).toLongOrNull() }.toList()
}

private fun findTotal(lines: List<String>, digits: Int): Long? {
    val usable = lines.map { if (NOT_TOTAL.containsMatchIn(it)) emptyList() else amountsIn(it, digits) }
    for (pattern in listOf(BEST_TOTAL, TOTAL)) {
        val totals = lines.indices.filter { pattern.containsMatchIn(lines[it]) && !NOT_TOTAL.containsMatchIn(lines[it]) }
            // The amount can land on the line below when columns are far apart.
            .mapNotNull { i -> usable[i].ifEmpty { usable.getOrNull(i + 1).orEmpty() }.lastOrNull() }
        if (totals.isNotEmpty()) return totals.max()
    }
    // Without decimals a long number could be anything, so don't guess.
    return if (digits > 0) usable.flatten().maxOrNull() else null
}

private val MONTHS = "jan feb mar apr may jun jul aug sep oct nov dec".split(" ")
private val NAMES = "(${MONTHS.joinToString("|")})[a-z]*"
private val YEAR_FIRST = Regex("""\b(20\d\d)\s*[-./년]\s*(\d{1,2})\s*[-./월]\s*(\d{1,2})(?!\d)""")
private val NUMERIC = Regex("""(?<!\d)(\d{1,2})[-./](\d{1,2})[-./](20\d\d|\d\d)(?!\d)""")
private val DAY_NAME = Regex("""(?<!\d)(\d{1,2})(?:st|nd|rd|th)?[\s.-]*$NAMES[\s.,-]*(20\d\d|\d\d)(?!\d)""", I)
private val NAME_DAY = Regex("""\b$NAMES[\s.]*(\d{1,2})(?:st|nd|rd|th)?[\s,]+(20\d\d|\d\d)(?!\d)""", I)

/** A real date from the last two years. */
private fun plausible(date: String, today: String): Boolean {
    val day = runCatching { LocalDate.parse(date) }.getOrNull() ?: return false
    val now = LocalDate.parse(today)
    return !day.isAfter(now) && !day.isBefore(now.minusYears(2))
}

private fun findDate(text: String, monthFirst: Boolean, today: String): String? {
    fun month(name: String) = "${MONTHS.indexOf(name.lowercase()) + 1}"
    val candidates = YEAR_FIRST.findAll(text).map { it.destructured.let { (y, m, d) -> Triple(y, m, d) } } +
        NUMERIC.findAll(text).map {
            val (a, b, y) = it.destructured
            if (b.toInt() > 12 || (monthFirst && a.toInt() <= 12)) Triple(y, a, b) else Triple(y, b, a)
        } +
        DAY_NAME.findAll(text).map { it.destructured.let { (d, m, y) -> Triple(y, month(m), d) } } +
        NAME_DAY.findAll(text).map { it.destructured.let { (m, d, y) -> Triple(y, month(m), d) } }
    return candidates.map { (y, m, d) -> "${if (y.length == 2) "20" else ""}$y-${m.padStart(2, '0')}-${d.padStart(2, '0')}" }.firstOrNull { plausible(it, today) }
}

private val NOT_SHOP = Regex("""receipt|invoice|welcome|thank|영\s*수\s*증""", I)
private val EDGES = Regex("""^[^\p{L}\d]+|[^\p{L}\d.)]+$""")

/** Picks the useful parts out of a receipt's recognised text. Anything uncertain is null. */
fun readReceiptText(text: String, currency: String, today: String): ReceiptFacts {
    val lines = text.lines().map(String::trim).filter(String::isNotEmpty)
    val shop = lines.take(6).firstOrNull { l ->
        val letters = l.count(Char::isLetter)
        letters >= 3 && letters > l.count { !it.isWhitespace() } * 0.6 && !NOT_SHOP.containsMatchIn(l)
    }
    return ReceiptFacts(shop?.replace(EDGES, "")?.take(60), findTotal(lines, currencyDigits(currency))?.takeIf { it > 0 }, findDate(text, currency == "USD", today))
}
