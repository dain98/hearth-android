package io.github.dain98.hearth.core

import java.net.URLEncoder

data class PayOption(val service: String, val to: String, val url: String?)

// From developer.paypal.com/docs/reports/reference/paypal-supported-currencies
private val PAYPAL = "AUD BRL CAD CNY CZK DKK EUR HKD HUF ILS JPY MYR MXN TWD NZD NOK PHP PLN GBP SGD SEK CHF THB USD".split(" ").toSet()
private val PAYPAL_WHOLE = setOf("HUF", "JPY", "TWD")

fun payOptions(paypal: String?, venmo: String?, zelle: String?, amount: Long, currency: String, note: String): List<PayOption> = buildList {
    val whole = moneyInput(amount, currency).toBigDecimal()
    val isWhole = whole.stripTrailingZeros().scale() <= 0
    val plain = if (currency in PAYPAL_WHOLE && isWhole) whole.toBigInteger().toString() else whole.toPlainString()
    if (paypal != null && currency in PAYPAL && (currency !in PAYPAL_WHOLE || isWhole)) add(PayOption("PayPal", paypal, "https://paypal.me/$paypal/$plain$currency"))
    if (currency != "USD") return@buildList
    if (venmo != null) add(PayOption("Venmo", venmo, "https://venmo.com/$venmo?txn=pay&amount=$plain&note=${URLEncoder.encode(note, "UTF-8").replace("+", "%20")}"))
    // Zelle lives inside each bank's app and has no link that takes an amount.
    if (zelle != null) add(PayOption("Zelle", zelle, null))
}
