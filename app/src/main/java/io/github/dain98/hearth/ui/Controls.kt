@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.dain98.hearth.ui

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import io.github.dain98.hearth.core.House
import io.github.dain98.hearth.core.Member
import io.github.dain98.hearth.data.ApiError
import io.github.dain98.hearth.data.Hearth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

val LocalHearth = compositionLocalOf<Hearth> { error("No Hearth") }
val LocalHouse = compositionLocalOf<House> { error("No house") }

val Corner = RoundedCornerShape(3.dp)

/** Runs one request at a time and keeps its error message for display. */
@Stable
class Task(private val scope: CoroutineScope, private val hearth: Hearth) {
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf("")

    fun run(work: suspend Task.() -> Unit) {
        if (busy) return
        busy = true
        error = ""
        scope.launch {
            try {
                work()
            } catch (e: ApiError) {
                error = e.message.orEmpty()
            } catch (e: Problem) {
                error = e.message.orEmpty()
            } finally {
                busy = false
            }
        }
    }
    suspend fun act(method: String, path: String, body: JsonElement? = null) = hearth.act(method, path, body)
}

@Composable
fun rememberTask(): Task {
    val scope = rememberCoroutineScope()
    val hearth = LocalHearth.current
    return remember { Task(scope, hearth) }
}

@Composable
fun MainButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) = Button(
    onClick, modifier.heightIn(min = 48.dp), enabled, Corner,
    colors = ButtonDefaults.buttonColors(Linen, Cloth, Linen.copy(alpha = .4f), Cloth), contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
) { Text(label, style = Strong, color = Cloth) }

@Composable
fun QuietButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, border: Color = Seam) = Button(
    onClick, modifier.heightIn(min = 48.dp).border(2.dp, if (enabled) border else Seam.copy(alpha = .5f), Corner), enabled, Corner,
    colors = ButtonDefaults.buttonColors(Color.Transparent, Linen, Color.Transparent, Linen.copy(alpha = .5f)), contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
) { Text(label, style = Strong) }

@Composable
fun Actions(modifier: Modifier = Modifier, content: @Composable FlowRowScope.() -> Unit) =
    FlowRow(modifier, Arrangement.spacedBy(10.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically, content = content)

@Composable
fun Title(text: String, modifier: Modifier = Modifier, style: TextStyle = Heading) = Text(text, modifier.semantics { heading() }, style = style)

@Composable
fun ErrorNote(text: String) {
    if (text.isEmpty()) return
    Text(
        text, Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Assertive }
            .drawBehind { drawRect(Linen, size = Size(5.dp.toPx(), size.height)) }.padding(start = 18.dp, top = 4.dp, bottom = 4.dp),
        style = Strong,
    )
}

@Composable
fun StatusNote(text: String) = Text(text, Modifier.semantics { liveRegion = LiveRegionMode.Polite })

@Composable
fun Field(
    label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, hint: String = "", placeholder: String = "", max: Int = 200,
    keyboard: KeyboardType = KeyboardType.Text, caps: KeyboardCapitalization = KeyboardCapitalization.Sentences, lines: Int = 1, enabled: Boolean = true, content: androidx.compose.ui.autofill.ContentType? = null,
) = Column(modifier.fillMaxWidth(), Arrangement.spacedBy(5.dp)) {
    val secret = keyboard == KeyboardType.Password
    Text(label, Modifier.clearAndSetSemantics {})
    OutlinedTextField(
        value, { if (it.length <= max) onChange(it) else onChange(it.take(max)) },
        Modifier.fillMaxWidth().semantics { contentDescription = label; content?.let { this[androidx.compose.ui.semantics.SemanticsProperties.ContentType] = it } },
        enabled = enabled, textStyle = Body, shape = Corner, singleLine = lines == 1, minLines = lines, maxLines = if (lines == 1) 1 else 14,
        placeholder = if (placeholder.isEmpty()) null else ({ Text(placeholder, color = Faded.copy(alpha = .75f)) }),
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(capitalization = if (secret || keyboard != KeyboardType.Text) KeyboardCapitalization.None else caps, keyboardType = keyboard, autoCorrectEnabled = caps != KeyboardCapitalization.None && !secret),
        colors = OutlinedTextFieldDefaults.colors(unfocusedBorderColor = Seam, focusedBorderColor = Linen, cursorColor = Linen, disabledTextColor = Linen.copy(alpha = .5f)),
    )
    if (hint.isNotEmpty()) Text(hint, style = Small)
}

@Composable
fun MoneyField(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, hint: String = "") =
    Field("$label (${LocalHouse.current.currency})", value, onChange, modifier, hint, keyboard = KeyboardType.Decimal, max = 16)

/** A closed list. Long ones can be searched. */
@Composable
fun <T> Choice(label: String, value: T, options: List<Pair<T, String>>, onChange: (T) -> Unit, modifier: Modifier = Modifier, hint: String = "", enabled: Boolean = true) {
    var open by remember { mutableStateOf(false) }
    val shown = options.firstOrNull { it.first == value }?.second.orEmpty()
    Column(modifier.fillMaxWidth(), Arrangement.spacedBy(5.dp)) {
        Text(label, Modifier.clearAndSetSemantics {})
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).border(2.dp, Seam, Corner).clickable(enabled, role = Role.DropdownList) { open = true }
                .semantics(mergeDescendants = true) { contentDescription = label }.padding(horizontal = 14.dp, vertical = 8.dp),
            Arrangement.SpaceBetween, Alignment.CenterVertically,
        ) {
            Text(shown, Modifier.weight(1f))
            Box(Modifier.size(12.dp).drawBehind {
                drawLine(Faded, Offset(0f, size.height * .3f), Offset(size.width / 2, size.height * .8f), 2.dp.toPx())
                drawLine(Faded, Offset(size.width / 2, size.height * .8f), Offset(size.width, size.height * .3f), 2.dp.toPx())
            })
        }
        if (hint.isNotEmpty()) Text(hint, style = Small)
    }
    if (open) Dialog({ open = false }) {
        var search by remember { mutableStateOf("") }
        val found = if (search.isBlank()) options else options.filter { it.second.contains(search.trim(), ignoreCase = true) }
        Surface(Modifier.fillMaxWidth(), Corner, Fold, border = androidx.compose.foundation.BorderStroke(2.dp, Seam)) {
            Column(Modifier.padding(vertical = 14.dp)) {
                Title(label, Modifier.padding(horizontal = 18.dp, vertical = 6.dp))
                if (options.size > 31) Field("Search", search, { search = it }, Modifier.padding(horizontal = 18.dp, vertical = 8.dp), caps = KeyboardCapitalization.None)
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(found) { (item, text) ->
                        Row(Modifier.fillMaxWidth().background(if (item == value) Seam else Color.Transparent).clickable { onChange(item); open = false }.heightIn(min = 48.dp).padding(horizontal = 18.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) { Text(text) }
                    }
                }
                if (found.isEmpty()) Text("Nothing matches that.", Modifier.padding(18.dp))
            }
        }
    }
}

@Composable
fun DateField(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, min: String? = null, max: String? = null) {
    var open by remember { mutableStateOf(false) }
    Column(modifier.fillMaxWidth(), Arrangement.spacedBy(5.dp)) {
        Text(label, Modifier.clearAndSetSemantics {})
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).border(2.dp, Seam, Corner).clickable(role = Role.Button) { open = true }.semantics(mergeDescendants = true) { contentDescription = label }.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) { Text(fullDate(value)) }
    }
    if (open) {
        fun millis(date: String) = LocalDate.parse(date).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val picker = rememberDatePickerState(millis(value), selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = (min == null || utcTimeMillis >= millis(min)) && (max == null || utcTimeMillis <= millis(max))
        })
        DatePickerDialog({ open = false }, {
            QuietButton("Use date", { picker.selectedDateMillis?.let { onChange(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toString()) }; open = false }, Modifier.padding(8.dp))
        }, dismissButton = { QuietButton("Cancel", { open = false }, Modifier.padding(8.dp)) }) { DatePicker(picker) }
    }
}

@Composable
fun CheckRow(checked: Boolean, onChange: (Boolean) -> Unit, content: @Composable () -> Unit) =
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(checked, role = Role.Checkbox, onValueChange = onChange), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Checkbox(checked, null, colors = CheckboxDefaults.colors(Linen, Seam, Cloth))
        content()
    }

@Composable
fun avatarOf(avatar: String?) = remember(avatar) {
    avatar?.let { runCatching { Base64.decode(it, Base64.DEFAULT).let { b -> BitmapFactory.decodeByteArray(b, 0, b.size) }?.asImageBitmap() }.getOrNull() }
}

/** Someone's photo framed in their colour, or their initial until they add one. */
@Composable
fun Avatar(name: String, color: String, avatar: String?, modifier: Modifier = Modifier, size: Int = 30) = Box(modifier.size(size.dp).border(3.dp, thread(color)).padding(3.dp).clearAndSetSemantics {}, Alignment.Center) {
    val picture = avatarOf(avatar)
    if (picture != null) Image(picture, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    else Text(name.take(name.offsetByCodePoints(0, minOf(1, name.length))), style = Strong.copy(fontSize = androidx.compose.ui.unit.TextUnit(size * .5f, androidx.compose.ui.unit.TextUnitType.Sp)))
}

@Composable
fun Person(member: Member, modifier: Modifier = Modifier) = Row(modifier, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
    if (member.avatar != null) Avatar(member.name, member.color, member.avatar) else Box(Modifier.size(8.dp, 24.dp).background(thread(member.color)))
    Text(if (member.id == LocalHouse.current.me.id) "You" else member.name)
}

/** Housemates still here, and anyone else this form already names. */
@Composable
fun people(include: Collection<Int> = emptyList()) = LocalHouse.current.members.filter { it.active || it.id in include }

@Composable
fun MemberChoice(label: String, value: Int, onChange: (Int) -> Unit, include: Collection<Int> = emptyList()) {
    val me = LocalHouse.current.me.id
    Choice(label, value, people(include).map { it.id to if (it.id == me) "${it.name} (you)" else it.name }, onChange)
}

/** A full-screen form. Back closes it. */
@Composable
fun Editor(title: String, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    BackHandler(onBack = onClose)
    Surface(Modifier.fillMaxSize().semantics { paneTitle = title }, color = Cloth) {
        Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing).imePadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(18.dp, 14.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Title(title, Modifier.weight(1f))
                QuietButton("Close", onClose)
            }
            Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(18.dp, 8.dp, 18.dp, 40.dp), Arrangement.spacedBy(18.dp), content = content)
        }
    }
}

/** A delete button that asks once more in place. */
@Composable
fun Remove(label: String, confirm: String, path: String, onDone: () -> Unit = {}) {
    var asking by rememberSaveable { mutableStateOf(false) }
    val task = rememberTask()
    if (!asking) return QuietButton(label, { asking = true })
    Column(Modifier.fillMaxWidth().background(Fold).padding(14.dp), Arrangement.spacedBy(12.dp)) {
        Text(confirm)
        Actions {
            QuietButton(label, { task.run { act("DELETE", path); onDone() } }, enabled = !task.busy, border = Linen)
            QuietButton("Keep it", { asking = false })
        }
        ErrorNote(task.error)
    }
}

/** A list row with a seam under it. */
@Composable
fun ListRow(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) = Column {
    Row(modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(vertical = 12.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically, content)
    Box(Modifier.fillMaxWidth().height(2.dp).background(Fold))
}

@Composable
fun OneLine(text: String, style: TextStyle = Body) = Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis, style = style)
