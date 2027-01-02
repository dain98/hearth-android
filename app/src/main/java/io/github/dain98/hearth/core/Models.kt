package io.github.dain98.hearth.core

import kotlinx.serialization.Serializable

// What the server sends. Fields added since the first release have defaults, so older servers still work.
@Serializable
data class Member(
    val id: Int, val name: String, val color: String, val avatar: String? = null, val isHost: Boolean, val active: Boolean,
    val paypal: String? = null, val venmo: String? = null, val zelle: String? = null,
)

@Serializable
data class Turn(
    val due: String, val memberId: Int, val done: Boolean,
    /** Overdue, and still theirs until the next turn is due. */
    val late: Boolean,
    /** Never done, and the next turn has since come round. */
    val missed: Boolean,
    /** Can be ticked or unticked now. */
    val open: Boolean,
)

@Serializable
data class Chore(
    val id: Int, val name: String, val schedule: Schedule, val turnBy: TurnBy, val rotation: List<Int>,
    /** Turns in this week and the three after it. A late turn from before comes first in this week. */
    val weeks: List<List<Turn>>,
    val later: List<Turn>,
    val next: Turn,
    val revision: Long? = null,
) {
    val turns get() = weeks.flatten() + later
}

@Serializable
data class Expense(
    val id: Int, val description: String, val note: String = "", val amount: Long, val payerId: Int, val date: String,
    val isPayment: Boolean, val hasReceipt: Boolean, val shares: List<Share>,
    val revision: Long? = null,
)

@Serializable
data class Spending(val expenses: List<Expense>, val moreExpenses: Boolean)

@Serializable
data class Bill(val id: Int, val description: String, val note: String = "", val amount: Long, val payerId: Int, val day: Int, val nextOn: String, val split: Split, val revision: Long? = null)

@Serializable
data class Supply(val id: Int, val name: String, val lastsDays: Int, val stockedOn: String, val daysLeft: Int, val needed: Boolean, val out: Boolean, val revision: Long? = null)

@Serializable
data class Note(val id: Int, val title: String, val body: String, val editedBy: Int, val editedOn: String, val revision: Int)

enum class Notice(val key: String, val daily: Boolean = false) {
    DUE_TODAY("dueToday", true), OVERDUE("overdue", true), LOW_SUPPLIES("lowSupplies", true),
    EXPENSES("expenses"), BILLS("bills"), PAYMENTS("payments"), CHANGES("changes"),
    HANDOVERS("handovers"), COMPLETIONS("completions"), SUPPLIES("supplies"), NOTES("notes"),
}

@Serializable data class Alert(val id: Long, val kind: String, val message: String)

@Serializable
data class Me(
    val id: Int, val ntfyTopic: String? = null,
    val notifications: Map<String, Boolean>? = null, val alerts: List<Alert>? = null,
) {
    fun wants(notice: Notice) = notifications?.get(notice.key) ?: notice.daily
    val wantsActivity get() = Notice.entries.any { !it.daily && wants(it) }
}
@Serializable data class Balance(val memberId: Int, val amount: Long)
@Serializable data class Vision(val url: String, val model: String, val hasKey: Boolean)

@Serializable
data class House(
    val me: Me, val name: String, val currency: String, val timezone: String, val reminderHour: Int,
    val today: String, val week: Int, val ntfyServer: String, val ledger: Long, val vision: Vision? = null,
    val members: List<Member>, val chores: List<Chore>, val expenses: List<Expense>, val balances: List<Balance>,
    val transfers: List<Transfer>, val bills: List<Bill>, val supplies: List<Supply>, val notes: List<Note> = emptyList(),
    val version: Long? = null, val moreExpenses: Boolean = false,
) {
    val active get() = members.filter { it.active }
    fun member(id: Int) = members.first { it.id == id }
    val myself get() = member(me.id)
    fun nameOf(id: Int) = if (id == me.id) "You" else member(id).name
}

@Serializable data class Session(val needsSetup: Boolean, val needsCode: Boolean = false, val signedIn: Boolean)
@Serializable data class Invite(val houseName: String, val resetFor: String? = null, val takenColors: List<String>)
@Serializable data class LinkPath(val path: String)

/** What someone gives back when they're handed a turn: their next one after it. */
fun turnInReturn(chore: Chore, given: Turn, to: Int) = chore.turns.firstOrNull { it.due > given.due && !it.done && it.memberId == to }

/** Everyone's next turn that still needs doing, one per chore, soonest first. */
fun myTurns(house: House): List<Pair<Chore, Turn>> = house.chores.mapNotNull { c ->
    c.turns.firstOrNull { !it.done && !it.missed && it.memberId == house.me.id }?.let { c to it }
}.sortedBy { it.second.due }

/** What to tell this housemate on `date`: the server's own reminder, worked out from the same rules. */
fun reminderFor(house: House, date: String): String? {
    fun due(on: String) = house.chores.filter { c -> c.turns.any { it.due == on && it.memberId == house.me.id && !it.done && !it.missed } }.joinToString { it.name }
    return buildList {
        if (house.me.wants(Notice.DUE_TODAY)) due(date).takeIf { it.isNotEmpty() }?.let { add("Due today: $it") }
        if (house.me.wants(Notice.OVERDUE)) due(addDays(date, -1)).takeIf { it.isNotEmpty() }?.let { add("Still to do: $it") }
        if (house.me.wants(Notice.LOW_SUPPLIES)) {
            val low = house.supplies.filter { it.needed }.joinToString { it.name }
            if (low.isNotEmpty()) add("Running low: $low")
        }
    }.joinToString("\n").ifEmpty { null }
}
