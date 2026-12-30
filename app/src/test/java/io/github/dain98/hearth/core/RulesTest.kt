package io.github.dain98.hearth.core

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** The same cases as test/shared.test.ts in the Hearth server, so both sides keep the same rules. */
class RulesTest {
    private fun shares(vararg p: Long) = p.mapIndexed { i, a -> Share(i + 1, a) }

    @Test fun `initials tell housemates apart`() {
        val house = listOf("naihyen", "Noah", "Nora", "Dain")
        assertEquals(listOf("na", "Noa", "Nor", "D"), house.map { n -> initials(n, house - n) })
        assertEquals("Sa", initials("Sam", listOf("Samantha")))
        assertEquals("🦊", initials("🦊 Fox", listOf("Allen")))
    }

    @Test fun `weeks turn over on Monday, including across a new year`() {
        assertEquals(0, weekdayOf("2026-12-28"))
        assertEquals(weekOf("2026-12-28"), weekOf("2027-01-03"))
        assertEquals(weekOf("2026-12-28") + 1, weekOf("2027-01-04"))
    }

    @Test fun `odd pennies are never lost and start with the payer`() {
        assertEquals(listOf(Share(3, 334), Share(1, 333), Share(2, 333)), splitEqually(1000, listOf(1, 2, 3), 3))
        assertEquals(2, splitEqually(2, listOf(1, 2, 3), 9).sumOf { it.amount })
    }

    @Test fun `every palette colour can be used at the same time`() = PALETTE.forEachIndexed { i, (name, hex) ->
        assertFalse(name, tooDark(hex))
        PALETTE.drop(i + 1).forEach { assertFalse("$name and ${it.first}", tooAlike(hex, it.second)) }
    }

    @Test fun `schedules land on the right dates`() {
        fun first(s: Schedule, from: String) = startFrom(s, from).let { start -> slots(s, TurnBy.TIME, start).take(3).toList() }
            .also { assertEquals(listOf(0, 1, 2), it.map(Slot::index)) }.map(Slot::date)
        assertEquals(listOf("2026-12-31", "2027-01-04", "2027-01-07"), first(Schedule.Week(1, listOf(0, 3)), "2026-12-30"))
        assertEquals(listOf("2027-01-05", "2027-01-19", "2027-02-02"), first(Schedule.Week(2, listOf(1)), "2026-12-30"))
        assertEquals(listOf("2027-01-31", "2027-02-28", "2027-03-31"), first(Schedule.Day(1, 31), "2027-01-31"))
        assertEquals(listOf("2027-01-01", "2028-01-01", "2029-01-01"), first(Schedule.Day(12, 1), "2026-12-28"))
        assertEquals(listOf("2027-01-02", "2027-02-06", "2027-03-06"), first(Schedule.Nth(1, 1, 5), "2026-12-28"))
        assertEquals(listOf("2027-01-31", "2027-02-28", "2027-03-28"), first(Schedule.Nth(1, -1, 6), "2027-01-31"))
    }

    @Test fun `schedules read as sentences and keep the server's JSON shape`() {
        assertEquals("Every day", describe(Schedule.Week(1, (0..6).toList())))
        assertEquals("Monday to Friday", describe(Schedule.Week(1, (0..4).toList())))
        assertEquals("Every other Sunday", describe(Schedule.Week(2, listOf(6))))
        assertEquals("Every 3 weeks on Monday and Thursday", describe(Schedule.Week(3, listOf(0, 3))))
        assertEquals("Last day of each month", describe(Schedule.Day(1, 31)))
        assertEquals("Every 3 months on the first Saturday", describe(Schedule.Nth(3, 1, 5)))
        val json = """{"kind":"nth","every":3,"nth":-1,"weekday":5}"""
        assertEquals(json, Json.encodeToString(Json.decodeFromString<Schedule>(json)))
    }

    @Test fun `payment links carry the exact amount, and only where the service takes the currency`() {
        fun links(amount: Long, currency: String) = payOptions("TheoT", "theo-t", "theo@example.com", amount, currency, "Rent & bills").map { it.service to it.url }
        assertEquals(listOf("PayPal" to "https://paypal.me/TheoT/21.77USD", "Venmo" to "https://venmo.com/theo-t?txn=pay&amount=21.77&note=Rent%20%26%20bills", "Zelle" to null), links(2177, "USD"))
        assertEquals(listOf("PayPal" to "https://paypal.me/TheoT/21.77GBP"), links(2177, "GBP"))
        assertEquals(listOf("PayPal" to "https://paypal.me/TheoT/1500JPY"), links(1500, "JPY"))
        assertEquals(emptyList<Any>(), links(30000, "KRW"))
        assertEquals(emptyList<Any>(), links(1050, "HUF"))
        assertEquals(listOf("PayPal" to "https://paypal.me/TheoT/11HUF"), links(1100, "HUF"))
    }

    @Test fun `receipts give up their total, date and shop`() {
        fun read(text: String, currency: String = "GBP") = readReceiptText(text, currency, "2026-12-28")
        assertEquals(ReceiptFacts("TESCO EXPRESS", 295, "2026-12-24"), read("TESCO EXPRESS\n24/12/2026 18:02\nMilk £1.55\nBread £1.40\nSubtotal £2.95\nTOTAL £2.95\nCash £10.00\nChange £7.05"))
        assertEquals(ReceiptFacts("TRADER JOE'S", 120539, "2026-12-05"), read("TRADER JOE'S\n12-05-2026\nEGGS $4.99\nSUBTOTAL $1,204.99\nTAX $0.40\nTOTAL $1,205 .39\nVISA 1,205.39", "USD"))
        assertEquals(ReceiptFacts("이마트 성수점", 12800, "2026-12-20"), read("이마트 성수점\n2026-12-20 13:22\n우유 2,980\n부가세 1,164\n합 계 12,800\n카드 12,800", "KRW"))
        assertEquals(ReceiptFacts("blur"), read("~~ -- 8\nblur"))
    }

    @Test fun `moving one percentage keeps the others in proportion, leaves locked ones alone and always totals 100`() {
        fun move(start: List<Share>, id: Int, to: Long, vararg locked: Int) = rebalance(start, id, to, locked.toList()).map { it.amount }
        assertEquals(listOf(7000L, 2000L, 1000L), move(shares(4000, 4000, 2000), 1, 7000))
        assertEquals(listOf(4000L, 4000L, 2000L), move(shares(5000, 5000, 0), 3, 2000))
        assertEquals(listOf(4000L, 3000L, 3000L), move(shares(10000, 0, 0), 1, 4000))
        assertEquals(listOf(4000L, 6000L, 0L), move(shares(4000, 3000, 3000), 2, 9000, 1))
        assertEquals(listOf(4000L, 6000L), move(shares(4000, 6000), 2, 1000, 1))
        for (to in 0L..10000L step 37) assertEquals(10000, move(shares(3333, 3333, 3334), 2, to).sum())
    }

    @Test fun `links in notes keep their own brackets, but not the punctuation around them`() {
        fun links(text: String) = linksIn(text).map { text.substring(it) }
        assertEquals(listOf("https://example.com/bins?week=1", "http://192.168.1.1/", "https://a.test/x"), links("Bins: https://example.com/bins?week=1. Router (http://192.168.1.1/), or [https://a.test/x]!"))
        assertEquals(listOf("https://en.wikipedia.org/wiki/It_(novel)", "http://[::1]", "http://[::1]:8080/a"), links("(https://en.wikipedia.org/wiki/It_(novel)) http://[::1] http://[::1]:8080/a."))
        assertEquals(emptyList<String>(), links("javascript:alert(1) https:// ftp://x.test"))
    }

    @Test fun `typed amounts are read exactly or not at all`() {
        assertEquals(1840L, parseMoney("18,4", "USD"))
        assertEquals(12800L, parseMoney("12800", "KRW"))
        listOf("", "1.234", "-5", "$5", "1 000", "99999999999999999999").forEach { assertEquals(it, null, parseMoney(it, "USD")) }
        assertEquals("18.40", moneyInput(1840, "USD"))
        assertEquals("12800", moneyInput(12800, "KRW"))
        assertEquals(listOf("33.5", "100", "0"), listOf(3350L, 10000L, 0L).map(::percentInput))
    }
}
