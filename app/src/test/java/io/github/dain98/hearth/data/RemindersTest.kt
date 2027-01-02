package io.github.dain98.hearth.data

import io.github.dain98.hearth.core.Alert
import io.github.dain98.hearth.core.Chore
import io.github.dain98.hearth.core.House
import io.github.dain98.hearth.core.Me
import io.github.dain98.hearth.core.Notice
import io.github.dain98.hearth.core.Schedule
import io.github.dain98.hearth.core.Supply
import io.github.dain98.hearth.core.Turn
import io.github.dain98.hearth.core.TurnBy
import io.github.dain98.hearth.core.reminderFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class RemindersTest {
    private val today = "2026-12-29"
    private val yesterday = "2026-12-28"
    private val evening = Instant.parse("2026-12-29T09:00:00Z")
    private val base = "https://home.test/"
    private fun chore(id: Int, name: String, due: String, member: Int = 1, missed: Boolean = false): Chore {
        val turn = Turn(due, member, done = false, late = due == yesterday, missed = missed, open = !missed)
        return Chore(id, name, Schedule.Week(1, listOf(0)), TurnBy.TIME, listOf(member), listOf(listOf(turn)), emptyList(), turn)
    }

    private val house = House(
        Me(1), "Home", "USD", "Asia/Seoul", 18, today, 2973, "", 0,
        members = emptyList(), expenses = emptyList(), balances = emptyList(), transfers = emptyList(), bills = emptyList(),
        chores = listOf(chore(1, "Bins", today), chore(2, "Dishes", yesterday), chore(3, "Floor", today, 2),
            chore(4, "Plants", yesterday, missed = true)),
        supplies = listOf(Supply(1, "Tea", 30, yesterday, 1, needed = true, out = false)),
    )

    @Test fun `legacy reminders and partial settings respect ownership and each daily choice`() {
        fun digest(vararg settings: Pair<String, Boolean>) = reminderFor(house.copy(me = Me(1, notifications = settings.toMap())), today)
        assertEquals("Due today: Bins\nStill to do: Dishes\nRunning low: Tea", reminderFor(house, today))
        assertEquals("Still to do: Dishes", digest("dueToday" to false, "lowSupplies" to false))
        assertEquals("Due today: Bins\nRunning low: Tea", digest("overdue" to false))
        assertNull(digest("dueToday" to false, "overdue" to false, "lowSupplies" to false, "notes" to true))
    }

    @Test fun `saving a draft leaves untouched and already updated choices alone`() {
        val refreshed = Me(1, notifications = mapOf("expenses" to true, "notes" to true, "overdue" to false))
        val edits = mapOf(Notice.EXPENSES to true, Notice.DUE_TODAY to false, Notice.BILLS to true)
        assertEquals(json.parseToJsonElement("""{"dueToday":false,"bills":true}"""), notificationChanges(refreshed, edits))
    }

    @Test fun `offline daily still fires once at the house hour without replaying activity`() {
        val me = Me(1, notifications = mapOf("notes" to true, "overdue" to false), alerts = listOf(Alert(7, "notes", "Old")))
        val home = Screen.Home(house.copy(me = me), "Offline", fromCache = true)
        val phone = Reminders(on = true, lastAlert = 6).forHouse(base, me)
        val sent = mutableListOf<Pair<String?, String?>>()
        fun poll(r: Reminders, now: Instant) = r.deliver(home, now) { daily, activity -> sent.add(daily to activity) }
        val early = poll(phone, evening.minusSeconds(1))
        assertEquals(emptyList<Any>(), sent)
        val after = poll(early, evening)
        poll(after, evening.plusSeconds(3600))
        assertEquals(listOf("Due today: Bins\nRunning low: Tea" to null), sent)
        assertEquals(6L, after.lastAlert)
    }

    @Test fun `alerts are independent of the digest and skip repeated muted and unknown entries permanently`() {
        val high = 5_000_000_000L
        val me = Me(1, notifications = mapOf("notes" to true, "changes" to true, "future" to true), alerts = listOf(
            Alert(high, "notes", "Seen"), Alert(high + 1, "changes", "Edited"), Alert(high + 1, "changes", "Duplicate"),
            Alert(high + 2, "notes", "Note added"), Alert(high + 3, "future", "Unknown"), Alert(high + 4, "bills", "Muted"),
        ))
        val phone = Reminders(on = true, lastAlert = high).forHouse(base, me)
        val sent = mutableListOf<Pair<String?, String?>>()
        fun poll(r: Reminders, who: Me) = r.deliver(Screen.Home(house.copy(me = who), null), evening) { d, a -> sent.add(d to a) }
        val after = poll(phone, me)
        val unmuted = me.copy(notifications = mapOf("notes" to true, "bills" to true))
        val quiet = poll(after, unmuted)
        poll(quiet, unmuted.copy(alerts = listOf(Alert(high + 5, "bills", "Bill posted"))))
        assertEquals(listOf("Due today: Bins\nStill to do: Dishes\nRunning low: Tea" to "Edited\nNote added", null to "Bill posted"), sent)
    }

    @Test fun `activity keeps unread batches together and counts overflow until dismissed`() {
        var unread = UnreadActivity().append("First\nSecond").append("Third")
        assertEquals("Third\nSecond\nFirst", unread.summary())
        for (i in 4..100) unread = unread.append("Update $i")
        assertEquals(100, unread.count)
        assertEquals((100 downTo 71).map { "Update $it" } + "+ 70 earlier updates", unread.summary().lines())
        assertEquals("After dismissal", UnreadActivity().append("After dismissal").summary())
    }

    @Test fun `a new house at another address cannot inherit this phone's consent even for the same member id`() {
        val phone = Reminders(on = true, sentOn = today, lastAlert = 100).forHouse(base, Me(1))
        assertEquals(Reminders(), phone.forHouse("https://other.test/", Me(1)))
    }
}
