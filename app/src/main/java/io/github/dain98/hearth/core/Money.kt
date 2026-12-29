package io.github.dain98.hearth.core

import kotlinx.serialization.Serializable

// All amounts are whole numbers of the currency's smallest unit. These rules match the server's.
@Serializable data class Share(val memberId: Int, val amount: Long)
@Serializable data class Transfer(val from: Int, val to: Int, val amount: Long)

/** Exactly one of these is set. */
@Serializable
data class Split(val equally: List<Int>? = null, val exactly: List<Share>? = null, val percentages: List<Share>? = null)

/** Splits evenly. Odd pennies go one each, starting with whoever paid. */
fun splitEqually(amount: Long, memberIds: List<Int>, payerId: Int): List<Share> {
    val ids = memberIds.distinct().sortedWith(compareBy({ it != payerId }, { it }))
    if (ids.isEmpty()) return emptyList()
    val base = amount / ids.size
    val odd = amount % ids.size
    return ids.mapIndexed { i, id -> Share(id, base + if (i < odd) 1 else 0) }
}

/** Divides a total in proportion to the weights. Odd pennies go to whoever lost the most to rounding. */
fun apportion(total: Long, weights: List<Share>): List<Share> {
    val whole = weights.sumOf { it.amount }
    val parts = weights.map { w -> Share(w.memberId, total * w.amount / whole) to total * w.amount % whole }
    val odd = total - parts.sumOf { it.first.amount }
    return parts.sortedByDescending { it.second }.mapIndexed { i, (s) -> s.copy(amount = s.amount + if (i < odd) 1 else 0) }
}

/** 100%, in the hundredths of a percent that percentages are counted in. */
const val ALL = 10_000L

/** The most one person can have, given what everyone else has locked. */
fun roomFor(shares: List<Share>, memberId: Int, locked: Collection<Int>) =
    ALL - shares.filter { it.memberId != memberId && it.memberId in locked }.sumOf { it.amount }

/** Sets one person's percentage. The others keep their proportions and make up the rest, except anyone locked. */
fun rebalance(from: List<Share>, memberId: Int, percent: Long, locked: Collection<Int>): List<Share> {
    val others = from.filter { it.memberId != memberId && it.memberId !in locked }
    if (others.isEmpty()) return from
    val room = roomFor(from, memberId, locked)
    val amount = percent.coerceIn(0, room)
    val weights = if (others.any { it.amount > 0 }) others else others.map { it.copy(amount = 1) }
    val next = apportion(room - amount, weights).associate { it.memberId to it.amount } + (memberId to amount)
    return from.map { it.copy(amount = next[it.memberId] ?: it.amount) }
}

fun shareOut(split: Split, amount: Long, payerId: Int): List<Share> =
    split.equally?.let { splitEqually(amount, it, payerId) } ?: split.exactly ?: apportion(amount, split.percentages.orEmpty())

// From ISO 4217, as the server has it. Phones' own tables differ between versions.
private val DIGITS = buildMap {
    "BIF CLP DJF GNF ISK JPY KMF KRW PYG RWF UGX UYI VND VUV XAF XOF XPF".split(" ").forEach { put(it, 0) }
    "BHD IQD JOD KWD LYD OMR TND".split(" ").forEach { put(it, 3) }
    put("CLF", 4); put("UYW", 4)
}
fun currencyDigits(currency: String) = DIGITS[currency] ?: 2

private val DECIMAL = Regex("""(\d+)(?:[.,](\d+))?""")

/** Reads "12.5" as a whole number of the smallest unit, given how many decimals it has. Null if it isn't one. */
fun parseDecimal(text: String, digits: Int): Long? {
    val (whole, part) = DECIMAL.matchEntire(text.trim())?.destructured ?: return null
    return if (part.length > digits) null else (whole + part.padEnd(digits, '0')).toLongOrNull()
}

/** Reads "18.40" or "18,40" as 1840. */
fun parseMoney(text: String, currency: String) = parseDecimal(text, currencyDigits(currency))

/** The amount as someone would type it: 1840 as "18.40". */
fun moneyInput(amount: Long, currency: String): String = amount.toBigDecimal().movePointLeft(currencyDigits(currency)).toPlainString()

/** Hundredths of a percent as someone would type them: 3350 as "33.5". */
fun percentInput(amount: Long): String = amount.toBigDecimal().movePointLeft(2).stripTrailingZeros().toPlainString()
