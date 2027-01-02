package io.github.dain98.hearth.data

import io.github.dain98.hearth.core.House
import io.github.dain98.hearth.core.Me
import io.github.dain98.hearth.core.Notice
import io.github.dain98.hearth.core.reminderFor
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.ZoneId

/** Untouched choices may have changed on another device while the form was open. */
fun notificationChanges(me: Me, edits: Map<Notice, Boolean>) = buildJsonObject {
    for ((notice, value) in edits) if (value != me.wants(notice)) put(notice.key, value)
}

/** Newest first, with an explicit count for anything that no longer fits in the shade. */
internal class UnreadActivity(val lines: List<String> = emptyList(), val count: Int = 0) {
    fun append(batch: String): UnreadActivity {
        val incoming = batch.lines()
        val recent = (incoming.asReversed() + lines).take(30)
        return UnreadActivity(recent, count + incoming.size)
    }

    fun summary(): String = buildString {
        append(lines.joinToString("\n"))
        if (count > lines.size) append("\n+ ${count - lines.size} earlier updates")
    }
}

private fun reminderDue(house: House, now: Instant, sentOn: String?): String? {
    val there = now.atZone(runCatching { ZoneId.of(house.timezone) }.getOrDefault(ZoneId.systemDefault()))
    val date = there.toLocalDate().toString()
    return date.takeIf { there.hour >= house.reminderHour && it != sentOn }
}

@Serializable
data class Reminders(
    val on: Boolean = false, val sentOn: String? = null,
    val base: String? = null, val memberId: Int? = null,
    val activity: Boolean = false, val lastAlert: Long? = null,
) {
    fun forHouse(base: String, me: Me): Reminders {
        if (this.base != null && (this.base != base || memberId != me.id)) return Reminders()
        if (!on) return this
        // A missing feed (old server or offline snapshot) isn't the same as an empty live feed.
        val cursor = lastAlert ?: me.alerts?.let { it.lastOrNull()?.id ?: 0L }
        val active = me.wantsActivity
        if (this.base == base && activity == active && lastAlert == cursor) return this
        return copy(base = base, memberId = me.id, activity = active, lastAlert = cursor)
    }

    fun deliver(home: Screen.Home, now: Instant, notify: (daily: String?, activity: String?) -> Unit): Reminders {
        if (!on) return this
        val house = home.house
        val date = reminderDue(house, now, sentOn)
        val daily = date?.let { reminderFor(house, it) }
        val feed = if (home.offline == null && !home.fromCache) house.me.alerts else null
        val latest = feed?.lastOrNull()?.id
        // The feed is oldest first. Consume muted entries too so unmuting never replays them.
        val cursor = if (lastAlert != null && latest != null && latest > lastAlert) latest else lastAlert
        val messages = if (activity && feed != null && lastAlert != null && cursor != lastAlert) {
            buildString {
                var seen: Long = lastAlert
                for (alert in feed) {
                    if (alert.id <= seen) continue
                    seen = alert.id
                    if (Notice.entries.none { !it.daily && it.key == alert.kind && house.me.wants(it) }) continue
                    if (isNotEmpty()) append('\n')
                    append(alert.message)
                }
            }.ifEmpty { null }
        } else null
        if (daily != null || messages != null) notify(daily, messages)
        if (date == null && cursor == lastAlert) return this
        return copy(sentOn = date ?: sentOn, lastAlert = cursor)
    }
}
