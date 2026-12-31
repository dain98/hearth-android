package io.github.dain98.hearth.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import io.github.dain98.hearth.core.Chore
import io.github.dain98.hearth.core.House
import io.github.dain98.hearth.core.LAST_DAY
import io.github.dain98.hearth.core.NTH
import io.github.dain98.hearth.core.Schedule
import io.github.dain98.hearth.core.Turn
import io.github.dain98.hearth.core.TurnBy
import io.github.dain98.hearth.core.WEEKDAYS
import io.github.dain98.hearth.core.addDays
import io.github.dain98.hearth.core.dateInWeek
import io.github.dain98.hearth.core.dayName
import io.github.dain98.hearth.core.describe
import io.github.dain98.hearth.core.initialsOf
import io.github.dain98.hearth.core.myTurns
import io.github.dain98.hearth.core.slots
import io.github.dain98.hearth.core.startFrom
import io.github.dain98.hearth.core.turnInReturn
import io.github.dain98.hearth.core.withEvery
import io.github.dain98.hearth.data.json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put
import kotlin.math.roundToInt

/** How many of your later turns show before asking for the rest. */
private const val SOON = 2

private fun columnName(house: House, i: Int) = when (i) {
    0 -> "This week"
    1 -> "Next week"
    else -> "From ${dayMonth(dateInWeek(house.week + i, 0))}"
}

private fun dueText(house: House, t: Turn) = when {
    t.due == house.today -> "due today"
    t.due == addDays(house.today, 1) -> "due tomorrow"
    t.late -> "was due ${weekday(t.due)}"
    else -> "due ${weekday(t.due)}"
}

@Composable
fun RotaPage(open: (String) -> Unit) {
    val house = LocalHouse.current
    var column by rememberSaveable { mutableIntStateOf(0) }
    val task = rememberTask()
    val turns = myTurns(house)
    val nextMonday = dateInWeek(house.week + 1, 0)
    val (mine, later) = turns.partition { it.second.due < nextMonday }
    var allLater by rememberSaveable { mutableStateOf(false) }

    Title(
        when {
            house.chores.isEmpty() -> "Who does what around here?"
            mine.isEmpty() -> "Nothing left for you this week"
            mine.size == 1 -> "One chore for you this week"
            else -> "${mine.size} chores for you this week"
        }, style = Headline,
    )
    if (house.chores.isEmpty()) {
        Text("Add the chores you share. Hearth takes turns for you and shows everyone whose week it is.")
        MainButton("Add chore", { open("chore:new") })
    }
    ErrorNote(task.error)

    if (mine.isNotEmpty()) Column {
        mine.forEach { (chore, t) ->
            ListRow {
                Column(Modifier.weight(1f).clickable(role = Role.Button) { open("turn:${chore.id}:${t.due}") }.heightIn(min = 48.dp), Arrangement.Center) {
                    Text(chore.name, style = Strong)
                    Text(dueText(house, t).replaceFirstChar(Char::uppercase), style = if (t.late) Small.copy(color = Linen) else Small)
                }
                MainButton("Done", { task.run { act("PUT", "/chores/${chore.id}/turns/${t.due}", done(true), chore.revision) } }, Modifier.semantics { contentDescription = "Mark as done: ${chore.name}" }, !task.busy)
            }
        }
    }

    if (later.isNotEmpty()) Column {
        Title("Coming up for you", Modifier.padding(bottom = 4.dp))
        later.take(if (allLater) later.size else SOON).forEach { (chore, t) ->
            Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { open("turn:${chore.id}:${t.due}") }.heightIn(min = 48.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Text(chore.name, Modifier.weight(1f))
                Text("${dayMonth(t.due)}, ${howSoon(house.today, t.due)}", style = Small)
            }
        }
        if (later.size > SOON) TextAction(if (allLater) "Show fewer" else "Show all ${later.size}", { allLater = !allLater })
    }

    if (house.chores.isNotEmpty()) Column {
        Row(Modifier.fillMaxWidth().offset(x = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Title("Rota", Modifier.offset(x = (-12).dp).weight(1f))
            IconAction(Glyph.BACK, "Earlier", { column-- }, enabled = column > 0)
            Text(columnName(house, column), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = Strong)
            IconAction(Glyph.NEXT, "Later", { column++ }, enabled = column < 3)
        }
        house.chores.forEach { c ->
            val week = c.weeks.getOrElse(column) { emptyList() }
            val alone = week.singleOrNull()
            Column(Modifier.padding(vertical = 10.dp), Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).clickable(onClickLabel = "Edit ${c.name}", role = Role.Button) { open("chore:${c.id}") }.heightIn(min = 48.dp), Arrangement.Center) {
                        Text(c.name, style = Strong)
                        Text(describe(c.schedule), style = Small)
                        if (c.weeks.all { it.isEmpty() }) Text("Next: ${house.nameOf(c.next.memberId)}, ${dayMonth(c.next.due)}", style = Small)
                    }
                    if (alone != null) Cell(house, alone, column == 0, Modifier.width(128.dp)) { open("turn:${c.id}:${alone.due}") }
                }
                // A week of daily turns fits on one line, each with its day underneath.
                if (week.size > 1) week.chunked(7).forEach { row ->
                    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(3.dp)) {
                        row.forEach { t ->
                            if (week.size > 3) Day(house, t, column == 0, Modifier.weight(1f)) { open("turn:${c.id}:${t.due}") }
                            else Cell(house, t, column == 0, Modifier.weight(1f)) { open("turn:${c.id}:${t.due}") }
                        }
                        if (week.size > 7) repeat(7 - row.size) { Box(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

private fun done(yes: Boolean) = buildJsonObject { put("done", yes) }

private enum class Weave { NOW, LATER, DONE, MISSED }

/** The cloth: solid now, twill later, washed out once done. */
private fun Modifier.cloth(color: Color, weave: Weave, late: Boolean) = clipToBounds().drawBehind {
    drawRect(when (weave) { Weave.NOW -> color; Weave.MISSED -> Fold; else -> Cloth })
    if (weave == Weave.DONE) drawRect(color.copy(alpha = .24f))
    if (weave == Weave.LATER) {
        val step = 11.dp.toPx()
        var x = -size.height
        while (x < size.width) { drawLine(color, Offset(x, size.height), Offset(x + size.height, 0f), 3.dp.toPx()); x += step }
    }
}.then(if (late) Modifier.border(4.dp, Linen) else Modifier)

@Composable
private fun Tag(text: String, plain: Boolean = false) = Box(Modifier.background(if (plain) Color.Transparent else Cloth).padding(horizontal = if (plain) 0.dp else 6.dp)) { OneLine(text, Small.copy(color = if (plain) Faded else Linen)) }

private fun weaveOf(t: Turn, now: Boolean) = when { t.done -> Weave.DONE; t.missed -> Weave.MISSED; now -> Weave.NOW; else -> Weave.LATER }

/** What a screen reader says for a turn, which also opens it. */
private fun Modifier.turn(house: House, t: Turn, onOpen: () -> Unit) = clickable(onClick = onOpen).clearAndSetSemantics {
    role = Role.Button
    contentDescription = listOf(house.member(t.memberId).name, weekdayDate(t.due), when { t.done -> "done"; t.late -> "late"; t.missed -> "missed"; else -> "" }).filter { it.isNotEmpty() }.joinToString()
    onClick { onOpen(); true }
}

@Composable
private fun Cell(house: House, t: Turn, now: Boolean, modifier: Modifier, onOpen: () -> Unit) {
    val member = house.member(t.memberId)
    val plain = t.done || t.missed
    Column(modifier.turn(house, t, onOpen).heightIn(min = 60.dp).cloth(thread(member.color), weaveOf(t, now), t.late).padding(7.dp), Arrangement.spacedBy(2.dp)) {
        Tag((if (t.done) "✓ " else "") + member.name, plain)
        Tag(if (t.missed) "Missed" else dayMonth(t.due), plain)
    }
}

/** One of many in a week: whose it is by colour and initial, over the day. */
@Composable
private fun Day(house: House, t: Turn, now: Boolean, modifier: Modifier, onOpen: () -> Unit) {
    val member = house.member(t.memberId)
    Column(modifier.turn(house, t, onOpen), Arrangement.spacedBy(2.dp), Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().heightIn(min = 44.dp).cloth(thread(member.color), weaveOf(t, now), t.late), Alignment.Center) {
            Tag(if (t.done) "✓" else house.initialsOf(member), t.done || t.missed)
        }
        val today = t.due == house.today
        OneLine(dayOnly(t.due), Small.copy(color = if (today) Linen else Faded, fontWeight = if (today) FontWeight.SemiBold else FontWeight.Normal))
    }
}

@Composable
fun TurnEditor(chore: Chore, turn: Turn, onClose: () -> Unit) = Sheet(chore.name, onClose) {
    val house = LocalHouse.current
    val task = rememberTask()
    val revision by rememberSaveable { mutableStateOf(chore.revision) }
    var to by rememberSaveable { mutableIntStateOf(house.active.firstOrNull { it.id != turn.memberId }?.id ?: turn.memberId) }
    var swap by rememberSaveable { mutableStateOf(false) }
    var giving by rememberSaveable { mutableStateOf(false) }
    val giveBack = if (to == turn.memberId) null else turnInReturn(chore, turn, to)
    val swapping = swap && giveBack != null
    fun change(body: JsonElement) = task.run { act("PUT", "/chores/${chore.id}/turns/${turn.due}", body, revision); onClose() }
    Person(house.member(turn.memberId))
    Text(if (turn.done) "Finished, for ${weekdayDate(turn.due)}." else "${if (turn.late || turn.missed) "Was due" else "Due"} ${weekdayDate(turn.due)}.")
    if (turn.open) MainButton(if (turn.done) "Mark as not done" else "Mark as done", { change(done(!turn.done)) }, enabled = !task.busy)
    if (!turn.done && house.active.size > 1 && !giving) TextAction("Give this turn to someone else", { giving = true })
    if (!turn.done && house.active.size > 1 && giving) {
        MemberChoice("Give this turn to", to, { to = it })
        if (giveBack != null) CheckRow(swap, { swap = it }) {
            Text("In return, ${if (turn.memberId == house.me.id) "you take" else "${house.member(turn.memberId).name} takes"} ${if (to == house.me.id) "your" else "${house.member(to).name}'s"} next turn (${weekdayDate(giveBack.due)})")
        }
        QuietButton(if (swapping) "Swap turns" else "Give turn", { change(buildJsonObject { put("memberId", to); put("swap", swapping) }) }, enabled = !task.busy && to != turn.memberId)
        Text("${if (swapping) "Only these two turns change." else "Only this turn changes."} The rest of the rota stays as it is.", style = Small)
    }
    ErrorNote(task.error)
}

private fun Schedule.text() = json.encodeToString(Schedule.serializer(), this)

@Composable
fun ChoreEditor(chore: Chore?, onClose: () -> Unit) = Editor(chore?.let { "Edit ${it.name}" } ?: "Add chore", onClose) {
    val house = LocalHouse.current
    val task = rememberTask()
    val revision by rememberSaveable { mutableStateOf(chore?.revision) }
    var name by rememberSaveable { mutableStateOf(chore?.name.orEmpty()) }
    var saved by rememberSaveable { mutableStateOf((chore?.schedule ?: Schedule.Week(1, listOf(6))).text()) }
    val schedule = json.decodeFromString(Schedule.serializer(), saved)
    var turnBy by rememberSaveable { mutableStateOf(chore?.turnBy ?: TurnBy.TIME) }
    var rotation by rememberSaveable { mutableStateOf(chore?.rotation ?: house.active.map { it.id }) }
    var picked by rememberSaveable { mutableStateOf<String?>(null) }
    // Kept from when this opened: a refresh at midnight mustn't make an untouched schedule look changed.
    val running = rememberSaveable { chore?.run { (weeks.flatten().firstOrNull { it.late || it.due >= house.today } ?: next).due }.orEmpty() }
    // An untouched schedule keeps its place; a changed one starts from today, or the date picked.
    val same = chore != null && schedule == chore.schedule
    val startOn = (if (schedule.every > 1) picked else null) ?: if (same) running else house.today
    val several = schedule is Schedule.Week && schedule.days.size > 1
    val by = if (several) turnBy else TurnBy.TIME

    Field("Chore", name, { name = it }, placeholder = "Bathroom", max = 40)
    ScheduleField(schedule) { saved = it.text() }
    if (schedule.every > 1) DateField("Starting from", startOn, { picked = it }, min = dateInWeek(house.week, 0), max = addDays(house.today, 730))
    Rotation(rotation) { rotation = it }
    if (several && rotation.size > 1) Choice("Switch person", turnBy, listOf(TurnBy.TIME to "After every turn", TurnBy.PERIOD to if (schedule.every == 1) "Every week" else "Every ${schedule.every} weeks"), { turnBy = it })
    if (rotation.isNotEmpty()) Column(Modifier.fillMaxWidth().background(Fold).padding(14.dp)) {
        val from = startFrom(schedule, startOn)
        Text(describe(schedule), style = Strong)
        slots(schedule, by, from).take(4).forEach { Text("${weekdayDate(it.date)}  ${house.nameOf(rotation[it.index % rotation.size])}") }
    }
    ErrorNote(task.error)
    MainButton(if (chore != null) "Save chore" else "Add chore", {
        task.run {
            val body = buildJsonObject {
                put("name", need(name, "The chore's name")); put("schedule", json.encodeToJsonElement(Schedule.serializer(), schedule))
                put("turnBy", json.encodeToJsonElement(by)); put("rotation", json.encodeToJsonElement(rotation))
                if (!same || startOn != running) put("startOn", startOn)
            }
            if (chore != null) act("PUT", "/chores/${chore.id}", body, revision) else act("POST", "/chores", body)
            onClose()
        }
    }, enabled = !task.busy)
    if (chore != null) Remove("Delete chore", "Delete ${chore.name} and its turns for everyone?", "/chores/${chore.id}", onClose, revision)
}

@Composable
private fun ScheduleField(value: Schedule, onChange: (Schedule) -> Unit) {
    var custom by rememberSaveable { mutableStateOf(false) }
    val weekday = when { value is Schedule.Nth -> value.weekday; value is Schedule.Week && value.days.size == 1 -> value.days[0]; else -> 6 }
    val presets = listOf(
        Schedule.Week(1, (0..6).toList()), Schedule.Week(1, (0..4).toList()), Schedule.Week(1, listOf(weekday)), Schedule.Week(2, listOf(weekday)),
        Schedule.Day(1, 1), Schedule.Day(1, LAST_DAY), Schedule.Nth(1, 1, weekday),
    )
    val options = (if (value in presets) presets else listOf(value) + presets).map<Schedule, Pair<Schedule?, String>> { it to describe(it) } + (null to "Custom…")
    Choice("How often", if (custom) null else value, options, { custom = it == null; if (it != null) onChange(it) })
    if (custom) {
        val s = if (value.every == 1) "" else "s"
        Choice("Repeat every", value.every, (1..52).map { it to "$it" }, { onChange(value.withEvery(it)) })
        Choice("Weeks or months", value is Schedule.Week, listOf(true to "week$s", false to "month$s"), { week -> if (week != (value is Schedule.Week)) onChange(if (week) Schedule.Week(value.every, listOf(weekday)) else Schedule.Day(value.every, 1)) })
        if (value !is Schedule.Week) {
            Choice("On the", (value as? Schedule.Nth)?.nth ?: 0, listOf(0 to "date") + NTH, { onChange(if (it == 0) Schedule.Day(value.every, 1) else Schedule.Nth(value.every, it, weekday)) })
            if (value is Schedule.Day) Choice("Date", value.day, (1..31).map { it to dayName(it) }, { onChange(value.copy(day = it)) })
            if (value is Schedule.Nth) Choice("Weekday", value.weekday, WEEKDAYS.mapIndexed { i, d -> i to d }, { onChange(value.copy(weekday = it)) })
        }
    }
    if (value is Schedule.Week && (custom || value.days.size < 7)) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp)) {
        WEEKDAYS.forEachIndexed { i, d ->
            val on = i in value.days
            Box(
                Modifier.weight(1f).height(48.dp).background(if (on) Linen else Color.Transparent, Corner).border(2.dp, if (on) Linen else Seam, Corner).toggleable(on, role = Role.Checkbox) {
                    // From a single day, tapping another moves the chore. Custom always adds and removes.
                    val days = if (!custom && value.days.size == 1) listOf(i) else if (on) value.days - i else (value.days + i).sorted()
                    if (days.isNotEmpty()) onChange(value.copy(days = days))
                }.semantics { contentDescription = d }, Alignment.Center,
            ) { Text(d.take(2), Modifier.clearAndSetSemantics {}, if (on) Cloth else Linen, style = Strong.copy(color = if (on) Cloth else Linen)) }
        }
    }
}

private val ROW = 56.dp

/** Housemates in turn order. Drag the handle to reorder. */
@Composable
private fun Rotation(value: List<Int>, onChange: (List<Int>) -> Unit) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
    val house = LocalHouse.current
    val row = with(LocalDensity.current) { ROW.toPx() }
    var dragging by remember { mutableStateOf<Int?>(null) }
    var by by remember { mutableFloatStateOf(0f) }
    val latest by rememberUpdatedState(value)
    fun moved(id: Int, to: Int) = (latest - id).toMutableList().apply { add(to.coerceIn(0, latest.size - 1), id) }.toList()
    val from = value.indexOf(dragging)
    val to = if (from < 0) -1 else (from + (by / row).roundToInt()).coerceIn(0, value.size - 1)
    Text("People")
    Text(if (value.size > 1) "Drag the handle to change who goes next." else "One person does this every time.", style = Small)
    Column {
        value.forEachIndexed { i, id ->
            key(id) {
                val name = house.nameOf(id)
                val shift = when { id == dragging -> by.coerceIn(-from * row, (value.size - 1 - from) * row); from < 0 -> 0f; i in (from + 1)..to -> -row; i in to..<from -> row; else -> 0f }
                Row(
                    Modifier.zIndex(if (id == dragging) 1f else 0f).offset { IntOffset(0, shift.roundToInt()) }.fillMaxWidth().height(ROW).background(if (id == dragging) Seam else Cloth).border(1.dp, Fold)
                        .semantics {
                            customActions = listOfNotNull(
                                if (i > 0) CustomAccessibilityAction("Move $name earlier") { onChange(moved(id, i - 1)); true } else null,
                                if (i < value.size - 1) CustomAccessibilityAction("Move $name later") { onChange(moved(id, i + 1)); true } else null,
                            )
                        }.padding(start = 4.dp),
                    Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(48.dp).draggable(rememberDraggableState { by += it }, Orientation.Vertical, enabled = value.size > 1, startDragImmediately = true, onDragStarted = { dragging = id; by = 0f }, onDragStopped = {
                            val end = (latest.indexOf(id) + (by / row).roundToInt()).coerceIn(0, latest.size - 1)
                            dragging = null; by = 0f
                            if (latest.indexOf(id) != end) onChange(moved(id, end))
                        }).drawBehind { listOf(.36f, .5f, .64f).forEach { drawLine(Faded, Offset(size.width * .28f, size.height * it), Offset(size.width * .72f, size.height * it), 2.dp.toPx()) } }.clearAndSetSemantics {},
                    )
                    Person(house.member(id), Modifier.weight(1f))
                    if (i == 0 && value.size > 1) Text("next up", style = Small)
                    if (value.size > 1) Box(Modifier.size(48.dp).clickable(role = Role.Button) { onChange(latest - id) }.semantics { contentDescription = "Remove $name from the rotation" }, Alignment.Center) { Text("×", Modifier.clearAndSetSemantics {}, style = Heading) }
                }
            }
        }
    }
    Actions { house.active.filter { it.id !in value }.forEach { m -> QuietButton("Add ${if (m.id == house.me.id) "yourself" else m.name}", { onChange(value + m.id) }) } }
}
