package io.github.dain98.hearth.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.dain98.hearth.core.Note
import io.github.dain98.hearth.core.linksIn
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

@Composable
fun NotesPage(open: (String) -> Unit) {
    val house = LocalHouse.current
    val any = house.notes.isNotEmpty()
    Title(if (any) "Notes" else "What should everyone know?", style = Headline)
    if (!any) Text("Keep things the house looks up here, like the Wi-Fi password or the landlord's number. Every housemate can read and edit them.")
    if (!any) MainButton("Add note", { open("note:new") })
    house.notes.forEach { n ->
        var all by rememberSaveable(n.id) { mutableStateOf(false) }
        var long by remember(n.id, n.body) { mutableStateOf(false) }
        Column {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Title(n.title, Modifier.weight(1f))
                IconAction(Glyph.EDIT, "Edit ${n.title}", { open("note:${n.id}") }, Modifier.offset(x = 12.dp), color = Faded)
            }
            if (n.body.isNotEmpty()) SelectionContainer {
                Text(buildAnnotatedString {
                    append(n.body)
                    linksIn(n.body).forEach { addLink(LinkAnnotation.Url(n.body.substring(it), TextLinkStyles(SpanStyle(textDecoration = TextDecoration.Underline))), it.first, it.last + 1) }
                }, maxLines = if (all) Int.MAX_VALUE else 6, overflow = TextOverflow.Ellipsis, onTextLayout = { if (it.hasVisualOverflow) long = true })
            }
            if (long) TextAction(if (all) "Show less" else "Show all", { all = !all }, Modifier.semantics { contentDescription = "${if (all) "Show less" else "Show all"} of ${n.title}" })
            Text("Edited by ${if (n.editedBy == house.me.id) "you" else house.member(n.editedBy).name}, ${dayMonth(n.editedOn)}", style = Small)
        }
    }
}

@Composable
fun NoteEditor(note: Note?, onClose: () -> Unit) = Editor(if (note != null) "Edit note" else "Add note", onClose) {
    var title by rememberSaveable { mutableStateOf(note?.title.orEmpty()) }
    var body by rememberSaveable { mutableStateOf(note?.body.orEmpty()) }
    // The version this was opened from. A refresh underneath mustn't let it overwrite someone else's edit.
    val revision by rememberSaveable { mutableIntStateOf(note?.revision ?: 0) }
    val task = rememberTask()
    Field("Title", title, { title = it }, placeholder = "Wi-Fi", max = 80)
    Field("Note", body, { body = it }, max = 5000, lines = 8)
    ErrorNote(task.error)
    MainButton(if (note != null) "Save note" else "Add note", {
        task.run {
            val sent = buildJsonObject { put("title", need(title, "The title")); put("body", body); if (note != null) put("revision", revision) }
            if (note != null) act("PUT", "/notes/${note.id}", sent) else act("POST", "/notes", sent)
            onClose()
        }
    }, enabled = !task.busy)
    if (note != null) Remove("Delete note", "Delete ${note.title} for everyone?", "/notes/${note.id}/$revision", onClose)
}
